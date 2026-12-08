package com.flowshortcuts.app.engine

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy
import androidx.annotation.RequiresApi
import com.flowshortcuts.app.MainActivity
import com.flowshortcuts.app.R
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.model.DndFilterMode
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.SystemModeMapping
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Google Pixel / 原生 Android (Android 14 / 15 / 16「模式 Modes」) 雙向即時同步橋接器：
 * - 以 Mutex 互斥鎖保護同步流程，防止 App 啟動與套件更新廣播同時執行造成重複模式。
 * - 每次同步完成後再次向系統查核 nm.automaticZenRules，強制清除任何重複或殘留規則，確保每個模式永遠只有唯一一筆。
 */
object PixelSystemModesBridge {

    private val syncMutex = Mutex()
    private val filterEventMutex = Mutex()

    @Volatile
    var lastAppZenPushElapsedMs: Long = 0L
        private set

    fun buildConditionUri(context: Context, focusModeId: String): Uri =
        Uri.Builder()
            .scheme(Condition.SCHEME)
            .authority(context.packageName)
            .appendPath("focus")
            .appendPath(focusModeId)
            .build()

    /**
     * 將所有勾選 embedInSystemModes 的專注模式同步註冊/更新至 Android 系統「模式 (Modes)」選單，
     * 並強制清理所有重複規則（例如並發啟動留下的雙份「東海高中」、「深度閱讀」）。
     */
    suspend fun syncModesToAndroidSystem(context: Context): Result<Int> = syncMutex.withLock {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(UnsupportedOperationException("Android 10 以上支援系統自動模式嵌入"))
        }
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            return Result.failure(SecurityException("請先授予「模式 / 勿擾存取權」即可嵌入 Pixel 系統模式清單"))
        }

        return runCatching {
            val repo = AppRepository.getInstance(appContext)
            val state = repo.getSnapshot()
            val existingSystemRules: Map<String, AutomaticZenRule> =
                runCatching { nm.automaticZenRules }.getOrNull() ?: emptyMap()

            if (!state.embedModesInAndroidSystem) {
                existingSystemRules.keys.forEach { ruleId ->
                    runCatching { nm.removeAutomaticZenRule(ruleId) }
                }
                repo.updateState { curr ->
                    curr.copy(focusModes = curr.focusModes.map { it.copy(systemZenRuleId = null) })
                }
                return@runCatching 0
            }

            // 依 focusModeId (conditionId 末段) 以及名稱建立索引，精準找出既有規則並刪除多餘複本
            val modeIdToRuleIds = mutableMapOf<String, MutableList<String>>()
            val nameToRuleIds = mutableMapOf<String, MutableList<String>>()
            existingSystemRules.forEach { (ruleId, rule) ->
                val seg = rule?.conditionId?.lastPathSegment
                if (!seg.isNullOrBlank()) {
                    modeIdToRuleIds.getOrPut(seg) { mutableListOf() }.add(ruleId)
                }
                val rName = rule?.name?.trim()
                if (!rName.isNullOrBlank()) {
                    nameToRuleIds.getOrPut(rName) { mutableListOf() }.add(ruleId)
                }
            }

            val keptRuleIds = mutableSetOf<String>()
            var syncedCount = 0
            val errors = mutableListOf<String>()

            val updatedModes = state.focusModes.map { mode ->
                if (mode.isBuiltInDefault || mode.isBuiltInPixelDnd || !mode.embedInSystemModes) {
                    mode.systemZenRuleId?.let { oldId ->
                        runCatching { nm.removeAutomaticZenRule(oldId) }
                    }
                    mode.copy(systemZenRuleId = null)
                } else {
                    val condUri = buildConditionUri(appContext, mode.id)
                    val candidates = (
                        listOfNotNull(mode.systemZenRuleId?.takeIf { existingSystemRules.containsKey(it) }) +
                            modeIdToRuleIds[mode.id].orEmpty() +
                            nameToRuleIds[mode.name.trim()].orEmpty()
                        )
                        .distinct()
                        .filter { it !in keptRuleIds }

                    val primaryExistingId = candidates.firstOrNull()

                    // 先把同一個專注模式多出來的重複規則全部移除
                    candidates.drop(1).forEach { dupId ->
                        runCatching { nm.removeAutomaticZenRule(dupId) }
                    }

                    val ruleResult = runCatching {
                        val primaryRule = buildZenRule(appContext, mode, condUri, minimalFallback = false)
                        upsertSingleRule(nm, primaryExistingId, primaryRule)
                    }.recoverCatching {
                        val fallbackRule = buildZenRule(appContext, mode, condUri, minimalFallback = true)
                        upsertSingleRule(nm, primaryExistingId, fallbackRule)
                    }

                    val finalRuleId = ruleResult.getOrElse { err ->
                        errors += "${mode.name}: ${err.message}"
                        null
                    }

                    if (!finalRuleId.isNullOrBlank()) {
                        syncedCount++
                        keptRuleIds += finalRuleId
                    }
                    mode.copy(systemZenRuleId = finalRuleId)
                }
            }

            // 【最終嚴格去重巡檢】重新向系統取得本 App 名下所有 AutomaticZenRule，凡不在 keptRuleIds 內者一律刪除！
            val liveRulesAfter = runCatching { nm.automaticZenRules }.getOrNull() ?: emptyMap()
            liveRulesAfter.keys.forEach { ruleId ->
                if (ruleId !in keptRuleIds) {
                    runCatching { nm.removeAutomaticZenRule(ruleId) }
                }
            }

            // 自動修正先前預設誤填「遊戲,開車」的自訂對應規則
            val cleanedMappings = state.systemModeMappings.map { m ->
                if (m.keywordsCsv == "遊戲,開車" && m.label != "自訂手機模式對應" && m.label.isNotBlank()) {
                    val targetName = updatedModes.firstOrNull { it.id == m.targetFocusModeId }?.name
                    val newKw = listOfNotNull(m.label.trim(), targetName?.trim())
                        .distinct()
                        .joinToString(",")
                    m.copy(keywordsCsv = newKw)
                } else {
                    m
                }
            }

            repo.updateState {
                it.copy(
                    focusModes = updatedModes,
                    systemModeMappings = cleanedMappings
                )
            }

            if (errors.isNotEmpty()) {
                repo.recordSystemSignal("部分模式同步提示：${errors.joinToString("; ")}")
            }

            pushActiveModeStateUnlocked(appContext, nm, updatedModes, state.activeFocusModeId)
            syncedCount
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun upsertSingleRule(
        nm: NotificationManager,
        existingId: String?,
        zenRule: AutomaticZenRule
    ): String? {
        if (existingId != null) {
            val updated = runCatching { nm.updateAutomaticZenRule(existingId, zenRule) }
                .getOrDefault(false)
            if (updated) return existingId
            // 若舊 ID 更新失敗，先移除舊 ID 再新增，確保絕不殘留雙份
            runCatching { nm.removeAutomaticZenRule(existingId) }
        }
        return nm.addAutomaticZenRule(zenRule)
    }

    /**
     * 當 App 內部切換專注模式時，將狀態即時推播給 Pixel 系統「模式 (Modes)」控制中心。
     */
    suspend fun pushActiveModeStateToSystem(context: Context, activeFocusModeId: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val appContext = context.applicationContext
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) return

        val state = AppRepository.getInstance(appContext).getSnapshot()
        if (!state.embedModesInAndroidSystem) return

        syncMutex.withLock {
            pushActiveModeStateUnlocked(appContext, nm, state.focusModes, activeFocusModeId)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun pushActiveModeStateUnlocked(
        appContext: Context,
        nm: NotificationManager,
        modes: List<FocusMode>,
        activeFocusModeId: String
    ) {
        val existingRules = runCatching { nm.automaticZenRules }.getOrNull() ?: emptyMap()
        lastAppZenPushElapsedMs = SystemClock.elapsedRealtime()

        modes.forEach { mode ->
            if (mode.isBuiltInDefault) return@forEach
            val condUri = buildConditionUri(appContext, mode.id)
            val ruleId = mode.systemZenRuleId?.takeIf { existingRules.containsKey(it) }
                ?: existingRules.entries.firstOrNull {
                    it.value?.conditionId?.lastPathSegment == mode.id
                }?.key
                ?: return@forEach

            val isActive = mode.id == activeFocusModeId
            val cond = Condition(
                condUri,
                if (isActive) "${mode.name}（Flow 桌布已套用）" else "未啟用",
                if (isActive) Condition.STATE_TRUE else Condition.STATE_FALSE,
                Condition.SOURCE_USER_ACTION
            )
            runCatching {
                nm.setAutomaticZenRuleState(ruleId, cond)
            }
        }
    }

    /**
     * 處理來自 Pixel 系統控制中心點選「模式」時的廣播 (ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED)。
     */
    suspend fun handleSystemZenRuleStatusChanged(
        context: Context,
        ruleId: String?,
        status: Int
    ) {
        if (ruleId.isNullOrBlank()) return
        val elapsedSinceSelfPush = SystemClock.elapsedRealtime() - lastAppZenPushElapsedMs
        if (elapsedSinceSelfPush < 2600L) return

        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        val state = repo.getSnapshot()
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val matchedMode = findFocusModeForRuleId(nm, state.focusModes, ruleId)
        val label = matchedMode?.name ?: runCatching { nm.getAutomaticZenRule(ruleId)?.name }.getOrNull() ?: ruleId
        repo.recordSystemSignal("Pixel 系統模式切換：$label (狀態=$status)")

        when (status) {
            NotificationManager.AUTOMATIC_RULE_STATUS_ACTIVATED -> {
                if (matchedMode != null && state.activeFocusModeId != matchedMode.id) {
                    FocusModeManager.activateFocusMode(
                        context = appContext,
                        focusModeId = matchedMode.id,
                        source = "Pixel 系統「模式」選單即時同步",
                        pushToSystemZenRules = false,
                        applyRawDndFilter = false
                    )
                } else if (matchedMode == null) {
                    matchTextToMappingAndApply(
                        context = appContext,
                        signalText = label,
                        packageName = "android",
                        isTurningOn = true,
                        sourceLabel = "Pixel 系統模式 ($label)"
                    )
                }
            }

            NotificationManager.AUTOMATIC_RULE_STATUS_DEACTIVATED,
            NotificationManager.AUTOMATIC_RULE_STATUS_DISABLED,
            NotificationManager.AUTOMATIC_RULE_STATUS_REMOVED -> {
                if (matchedMode != null && state.activeFocusModeId == matchedMode.id) {
                    val anotherActive = findCurrentlyActiveEmbeddedMode(nm, state.focusModes, excludeId = matchedMode.id)
                    FocusModeManager.activateFocusMode(
                        context = appContext,
                        focusModeId = anotherActive?.id ?: "default",
                        source = if (anotherActive != null) {
                            "Pixel 系統切換至「${anotherActive.name}」"
                        } else {
                            "Pixel 系統關閉「${matchedMode.name}」自動還原日常"
                        },
                        pushToSystemZenRules = false,
                        applyRawDndFilter = anotherActive == null
                    )
                }
            }
        }
    }

    /**
     * 由 ScheduleAlarmReceiver (0 秒冷啟動)、NotificationListenerService 與 AutomationMonitorService 呼叫：
     * 當使用者在 Pixel 控制中心點擊最上方的原生「⊖ 零打擾」按鈕時即時切換為「零打擾」專屬桌布，關閉時自動還原日常桌布！
     */
    suspend fun onSystemInterruptionFilterChanged(context: Context, currentFilter: Int) =
        filterEventMutex.withLock {
            val elapsedSinceAppDnd = SystemClock.elapsedRealtime() - FocusModeManager.lastAppDndChangeElapsedMs
            val elapsedSinceZenPush = SystemClock.elapsedRealtime() - lastAppZenPushElapsedMs
            if (elapsedSinceAppDnd < 2600L || elapsedSinceZenPush < 2600L) return@withLock

            val appContext = context.applicationContext
            val repo = AppRepository.getInstance(appContext)
            val state = repo.getSnapshot()
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // 1. 優先檢查是否有某一個由 Flow 嵌入 Pixel 系統的專注模式正處於 STATE_TRUE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && nm.isNotificationPolicyAccessGranted) {
                val activeEmbedded = findCurrentlyActiveEmbeddedMode(nm, state.focusModes, excludeId = null)
                if (activeEmbedded != null) {
                    if (state.activeFocusModeId != activeEmbedded.id) {
                        repo.recordSystemSignal("Pixel 系統模式啟用：${activeEmbedded.name}")
                        FocusModeManager.activateFocusMode(
                            context = appContext,
                            focusModeId = activeEmbedded.id,
                            source = "Pixel 系統模式即時連動",
                            pushToSystemZenRules = false,
                            applyRawDndFilter = false
                        )
                    }
                    return@withLock
                }
            }

            // 2. 無嵌入規則啟用時，即代表使用者點擊的是 Pixel 原生「⊖ 零打擾」按鈕（或原生自建模式）
            if (!state.syncWithSystemDnd) return@withLock

            val systemDndIsActive = currentFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                currentFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN

            if (systemDndIsActive) {
                val preferredMode = state.focusModes.firstOrNull {
                    !it.isBuiltInDefault && it.id == state.systemDndFallbackFocusModeId
                } ?: state.focusModes.firstOrNull { it.isBuiltInPixelDnd }
                    ?: state.focusModes.firstOrNull { !it.isBuiltInDefault }

                if (preferredMode != null && state.activeFocusModeId != preferredMode.id) {
                    repo.recordSystemSignal("偵測到 Pixel「⊖ 零打擾」開啟 → 套用「${preferredMode.name}」桌布")
                    FocusModeManager.activateFocusMode(
                        context = appContext,
                        focusModeId = preferredMode.id,
                        source = "Pixel 控制中心「零打擾」同步",
                        pushToSystemZenRules = false,
                        applyRawDndFilter = false
                    )
                }
            } else if (state.activeFocusModeId != "default") {
                repo.recordSystemSignal("偵測到 Pixel「⊖ 零打擾」關閉 → 自動還原日常桌布")
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = "default",
                    source = "Pixel 控制中心關閉「零打擾」還原",
                    pushToSystemZenRules = false,
                    applyRawDndFilter = false
                )
            }
        }

    /**
     * 將 Google 數位健康 (com.google.android.apps.wellbeing) 或系統模式通知文字比對關鍵字對應表，即時切換桌布！
     */
    suspend fun matchTextToMappingAndApply(
        context: Context,
        signalText: String,
        packageName: String,
        isTurningOn: Boolean,
        sourceLabel: String
    ): Boolean {
        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        val state = repo.getSnapshot()

        val matchedMapping: SystemModeMapping = state.systemModeMappings
            .filter { it.enabled }
            .firstOrNull { mapping ->
                val pkgAllowed = mapping.packageFilterCsv.isBlank() ||
                    mapping.packageFilterCsv.split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .any { pkg -> packageName.equals(pkg, ignoreCase = true) }
                if (!pkgAllowed) return@firstOrNull false

                val targetModeName = state.focusModes
                    .firstOrNull { it.id == mapping.targetFocusModeId }
                    ?.name
                    .orEmpty()

                val effectiveCsv = if (mapping.keywordsCsv == "遊戲,開車" && mapping.label != "自訂手機模式對應") {
                    ""
                } else {
                    mapping.keywordsCsv
                }

                val keywords = (
                    effectiveCsv.split(",") +
                        listOf(mapping.label, targetModeName)
                    )
                    .map { it.trim() }
                    .filter { it.length >= 2 }
                    .distinct()

                keywords.any { kw -> signalText.contains(kw, ignoreCase = true) }
            } ?: return false

        repo.recordSystemSignal("$sourceLabel (${if (isTurningOn) "啟動" else "結束"}) → ${matchedMapping.label}")

        if (isTurningOn) {
            if (state.activeFocusModeId != matchedMapping.targetFocusModeId) {
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = matchedMapping.targetFocusModeId,
                    source = sourceLabel
                )
            }
        } else if (matchedMapping.revertOnEnd) {
            if (state.activeFocusModeId == matchedMapping.targetFocusModeId) {
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = "default",
                    source = "$sourceLabel（結束自動還原日常）"
                )
            }
        }
        return true
    }

    fun openPixelSystemModesSettings(context: Context) {
        val intent = Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure {
                val fallback = Intent(Settings.ACTION_SOUND_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(fallback) }
            }
    }

    private fun findFocusModeForRuleId(
        nm: NotificationManager,
        modes: List<FocusMode>,
        ruleId: String
    ): FocusMode? {
        modes.firstOrNull { it.systemZenRuleId == ruleId }?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && nm.isNotificationPolicyAccessGranted) {
            val rule = runCatching { nm.getAutomaticZenRule(ruleId) }.getOrNull()
            val lastSeg = rule?.conditionId?.lastPathSegment
            if (!lastSeg.isNullOrBlank()) {
                modes.firstOrNull { it.id == lastSeg }?.let { return it }
            }
            val rName = rule?.name?.trim()
            if (!rName.isNullOrBlank()) {
                modes.firstOrNull { it.name.trim() == rName }?.let { return it }
            }
        }
        return null
    }

    private fun findCurrentlyActiveEmbeddedMode(
        nm: NotificationManager,
        modes: List<FocusMode>,
        excludeId: String?
    ): FocusMode? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !nm.isNotificationPolicyAccessGranted) {
            return null
        }
        val existingRules = runCatching { nm.automaticZenRules }.getOrNull() ?: emptyMap()
        return modes.firstOrNull { mode ->
            if (mode.isBuiltInDefault || mode.id == excludeId) return@firstOrNull false
            val rid = mode.systemZenRuleId?.takeIf { existingRules.containsKey(it) }
                ?: existingRules.entries.firstOrNull {
                    it.value?.conditionId?.lastPathSegment == mode.id ||
                        it.value?.name?.trim() == mode.name.trim()
                }?.key
                ?: return@firstOrNull false
            val ruleState = runCatching { nm.getAutomaticZenRuleState(rid) }
                .getOrDefault(Condition.STATE_FALSE)
            ruleState == Condition.STATE_TRUE
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun buildZenRule(
        context: Context,
        mode: FocusMode,
        condUri: Uri,
        minimalFallback: Boolean
    ): AutomaticZenRule {
        val configComponent = ComponentName(context, MainActivity::class.java)
        val filter = zenRuleSafeInterruptionFilter(mode.dndMode)
        val policy = zenPolicyForRule(mode.dndMode)

        return if (Build.VERSION.SDK_INT >= 35 && !minimalFallback) {
            val effects = ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(mode.pixelGrayscale)
                .setShouldDimWallpaper(mode.pixelDimWallpaper)
                .setShouldUseNightMode(mode.pixelDarkTheme)
                .build()

            val builder = AutomaticZenRule.Builder(mode.name, condUri)
                .setConfigurationActivity(configComponent)
                .setInterruptionFilter(filter)
                .setDeviceEffects(effects)
                .setType(zenRuleTypeFor(mode))
                .setIconResId(zenIconResFor(mode.iconName))
                .setTriggerDescription("Flow 捷徑自動換桌布 • ${mode.dndMode.label}")
                .setManualInvocationAllowed(true)
                .setEnabled(true)

            if (policy != null) {
                builder.setZenPolicy(policy)
            }
            builder.build()
        } else {
            AutomaticZenRule(
                mode.name,
                null,
                configComponent,
                condUri,
                policy,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                true
            )
        }
    }

    private fun zenIconResFor(iconName: String): Int = when (iconName) {
        "Work", "Code" -> R.drawable.ic_zen_work
        "MenuBook" -> R.drawable.ic_zen_book
        "FitnessCenter" -> R.drawable.ic_zen_fitness
        "SelfImprovement" -> R.drawable.ic_zen_spa
        "Bedtime" -> R.drawable.ic_zen_mode
        else -> R.drawable.ic_zen_sparkle
    }

    private fun zenRuleSafeInterruptionFilter(dnd: DndFilterMode): Int = when (dnd) {
        DndFilterMode.ALL, DndFilterMode.UNCHANGED -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
        DndFilterMode.PRIORITY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
        DndFilterMode.ALARMS -> NotificationManager.INTERRUPTION_FILTER_ALARMS
        DndFilterMode.NONE -> NotificationManager.INTERRUPTION_FILTER_NONE
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun zenPolicyForRule(dnd: DndFilterMode): ZenPolicy? {
        return when (dnd) {
            DndFilterMode.ALL, DndFilterMode.UNCHANGED -> ZenPolicy.Builder()
                .allowAllSounds()
                .showAllVisualEffects()
                .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE)
                .allowMessages(ZenPolicy.PEOPLE_TYPE_ANYONE)
                .allowConversations(ZenPolicy.CONVERSATION_SENDERS_ANYONE)
                .allowReminders(true)
                .allowEvents(true)
                .allowAlarms(true)
                .allowMedia(true)
                .allowSystem(true)
                .allowRepeatCallers(true)
                .build()

            DndFilterMode.PRIORITY -> ZenPolicy.Builder()
                .allowAlarms(true)
                .allowMedia(true)
                .allowCalls(ZenPolicy.PEOPLE_TYPE_STARRED)
                .allowMessages(ZenPolicy.PEOPLE_TYPE_STARRED)
                .allowReminders(true)
                .allowEvents(true)
                .build()

            DndFilterMode.ALARMS, DndFilterMode.NONE -> null
        }
    }

    @RequiresApi(35)
    private fun zenRuleTypeFor(mode: FocusMode): Int = when (mode.id) {
        "sleep" -> AutomaticZenRule.TYPE_BEDTIME
        "work", "reading" -> AutomaticZenRule.TYPE_IMMERSIVE
        else -> AutomaticZenRule.TYPE_OTHER
    }
}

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

/**
 * Google Pixel / 原生 Android (Android 14 / 15 / 16「模式 Modes」) 雙向即時同步橋接器：
 * 1. 將 Flow 捷徑內的專注模式以 AutomaticZenRule 直接註冊進 Android 系統內建「模式」清單與下拉控制中心。
 * 2. App 內切換專注模式時，透過 setAutomaticZenRuleState 即時點亮 Pixel 系統控制中心的對應模式。
 * 3. 使用者在 Pixel 控制中心點開/關閉「模式」時，透過 ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED 與
 *    NotificationListenerService 0 秒喚醒 App 自動更換對應桌布（即使 App 已被滑掉關閉也能即時換圖）。
 */
object PixelSystemModesBridge {

    @Volatile
    var lastAppZenPushElapsedMs: Long = 0L
        private set

    fun buildConditionUri(context: Context, focusModeId: String): Uri =
        Condition.newId(context)
            .appendPath("focus")
            .appendPath(focusModeId)
            .build()

    /**
     * 將所有勾選 embedInSystemModes 的專注模式同步註冊/更新至 Android 系統「模式 (Modes)」選單。
     * 每個專注模式皆獨立容錯保護，絕不因單一規則失敗而中斷整批同步。
     */
    suspend fun syncModesToAndroidSystem(context: Context): Result<Int> {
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

            // 建立 conditionUri 與名稱對照表，清理先前未寫回 ID 的殘留重複規則
            val uriToRuleIds = mutableMapOf<String, MutableList<String>>()
            existingSystemRules.forEach { (ruleId, rule) ->
                val uriStr = rule?.conditionId?.toString()
                if (!uriStr.isNullOrBlank()) {
                    uriToRuleIds.getOrPut(uriStr) { mutableListOf() }.add(ruleId)
                }
            }

            val validConditionUris = mutableSetOf<String>()
            val keptRuleIds = mutableSetOf<String>()
            var syncedCount = 0
            val errors = mutableListOf<String>()

            val updatedModes = state.focusModes.map { mode ->
                if (mode.isBuiltInDefault || !mode.embedInSystemModes) {
                    mode.systemZenRuleId?.let { oldId ->
                        runCatching { nm.removeAutomaticZenRule(oldId) }
                    }
                    mode.copy(systemZenRuleId = null)
                } else {
                    val condUri = buildConditionUri(appContext, mode.id)
                    validConditionUris += condUri.toString()

                    val matchingIds = uriToRuleIds[condUri.toString()].orEmpty()
                    val existingId = mode.systemZenRuleId?.takeIf { existingSystemRules.containsKey(it) }
                        ?: matchingIds.firstOrNull()

                    // 移除同一個 conditionUri 的多餘重複規則
                    matchingIds.filter { it != existingId }.forEach { dupId ->
                        runCatching { nm.removeAutomaticZenRule(dupId) }
                    }

                    val ruleResult = runCatching {
                        val primaryRule = buildZenRule(appContext, mode, condUri, minimalFallback = false)
                        upsertSingleRule(nm, existingId, primaryRule)
                    }.recoverCatching {
                        val fallbackRule = buildZenRule(appContext, mode, condUri, minimalFallback = true)
                        upsertSingleRule(nm, existingId, fallbackRule)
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

            // 清理已被刪除的舊模式規則
            existingSystemRules.forEach { (ruleId, rule) ->
                val uriStr = rule?.conditionId?.toString().orEmpty()
                if (ruleId !in keptRuleIds &&
                    (uriStr.contains("${appContext.packageName}/focus/") || uriStr !in validConditionUris)
                ) {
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

            pushActiveModeStateToSystem(appContext, state.activeFocusModeId)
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

        val existingRules = runCatching { nm.automaticZenRules }.getOrNull() ?: emptyMap()
        lastAppZenPushElapsedMs = SystemClock.elapsedRealtime()

        state.focusModes.forEach { mode ->
            if (mode.isBuiltInDefault) return@forEach
            val condUri = buildConditionUri(appContext, mode.id)
            val ruleId = mode.systemZenRuleId?.takeIf { existingRules.containsKey(it) }
                ?: existingRules.entries.firstOrNull { it.value?.conditionId == condUri }?.key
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
     * 由 NotificationListenerService 與 AutomationMonitorService 共同呼叫的即時勿擾/模式變化處理。
     */
    suspend fun onSystemInterruptionFilterChanged(context: Context, currentFilter: Int) {
        val elapsedSinceAppDnd = SystemClock.elapsedRealtime() - FocusModeManager.lastAppDndChangeElapsedMs
        val elapsedSinceZenPush = SystemClock.elapsedRealtime() - lastAppZenPushElapsedMs
        if (elapsedSinceAppDnd < 2600L || elapsedSinceZenPush < 2600L) return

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
                return
            }
        }

        // 2. 若開啟的是「Pixel 系統內建自建模式 / 一般請勿打擾」(Android 不對外公開其他套件模式名稱，但會變更 InterruptionFilter)
        if (!state.syncWithSystemDnd) return

        val systemDndIsActive = currentFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            currentFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN

        if (systemDndIsActive && state.activeFocusModeId == "default") {
            val userFallbackMode = state.focusModes.firstOrNull {
                !it.isBuiltInDefault && it.id == state.systemDndFallbackFocusModeId
            }
            val preferredMode = if (currentFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS &&
                state.systemDndFallbackFocusModeId == "work"
            ) {
                state.focusModes.firstOrNull { it.id == "sleep" } ?: userFallbackMode
            } else {
                userFallbackMode
            } ?: state.focusModes.firstOrNull { !it.isBuiltInDefault }

            if (preferredMode != null) {
                repo.recordSystemSignal("偵測到 Pixel 系統勿擾/自建模式開啟 → 套用「${preferredMode.name}」")
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = preferredMode.id,
                    source = "Pixel 控制中心模式/勿擾同步",
                    pushToSystemZenRules = false,
                    applyRawDndFilter = false
                )
            }
        } else if (!systemDndIsActive && state.activeFocusModeId != "default") {
            repo.recordSystemSignal("偵測到 Pixel 系統勿擾/模式關閉 → 自動還原日常桌布")
            FocusModeManager.activateFocusMode(
                context = appContext,
                focusModeId = "default",
                source = "Pixel 控制中心關閉模式自動還原",
                pushToSystemZenRules = false,
                applyRawDndFilter = false
            )
        }
    }

    /**
     * 將 Google 數位健康 (com.google.android.apps.wellbeing) 或系統模式通知文字比對關鍵字對應表（含規則名稱與目標專注名稱），即時切換桌布！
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
            val rid = mode.systemZenRuleId
                ?: existingRules.entries.firstOrNull {
                    it.value?.conditionId?.lastPathSegment == mode.id
                }?.key
                ?: return@firstOrNull false
            val ruleState = runCatching { nm.getAutomaticZenRuleState(rid) }
                .getOrDefault(Condition.STATE_FALSE)
            ruleState == Condition.STATE_TRUE
        }
    }

    /**
     * 注意：Android NotificationManagerService 規定 AutomaticZenRule 的 interruptionFilter
     * 不可為 INTERRUPTION_FILTER_ALL (否則會拋出 IllegalArgumentException)！
     * 因此當模式設定為「允許所有通知 (ALL)」時，使用 INTERRUPTION_FILTER_PRIORITY 搭配全放行 ZenPolicy，
     * 即可既合法嵌入 Pixel 系統「模式」選單，又不阻擋任何來電與訊息通知！
     */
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
                .setIconResId(R.drawable.ic_zen_mode)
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

    private fun zenRuleSafeInterruptionFilter(dnd: DndFilterMode): Int = when (dnd) {
        // Android 規定 AutomaticZenRule 不可傳入 FILTER_ALL，改用 FILTER_PRIORITY + 全開放 ZenPolicy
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

            // FILTER_ALARMS 與 FILTER_NONE 不附加自訂 ZenPolicy，避免 Android 系統校驗衝突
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

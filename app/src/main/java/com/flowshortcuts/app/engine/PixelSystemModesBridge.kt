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
 * Google Pixel / 原生 Android (尤指 Android 14 / 15「模式 Modes」) 雙向即時同步橋接器：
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
     * @return 成功嵌入系統模式選單的數量
     */
    suspend fun syncModesToAndroidSystem(context: Context): Result<Int> {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(UnsupportedOperationException("Android 10 以上支援系統自動模式嵌入"))
        }
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            return Result.failure(SecurityException("請先授予「勿擾 / 模式存取權」即可嵌入 Pixel 系統模式清單"))
        }

        return runCatching {
            val repo = AppRepository.getInstance(appContext)
            val state = repo.getSnapshot()
            val existingSystemRules: Map<String, AutomaticZenRule> = nm.automaticZenRules ?: emptyMap()

            if (!state.embedModesInAndroidSystem) {
                existingSystemRules.keys.forEach { ruleId ->
                    runCatching { nm.removeAutomaticZenRule(ruleId) }
                }
                repo.updateState { curr ->
                    curr.copy(focusModes = curr.focusModes.map { it.copy(systemZenRuleId = null) })
                }
                return@runCatching 0
            }

            // 建立 conditionUri -> existingRuleId 對照表，避免重複新增
            val uriToRuleId = mutableMapOf<String, String>()
            existingSystemRules.forEach { (ruleId, rule) ->
                rule?.conditionId?.toString()?.let { uriStr ->
                    uriToRuleId[uriStr] = ruleId
                }
            }

            val validConditionUris = mutableSetOf<String>()
            var syncedCount = 0

            val updatedModes = state.focusModes.map { mode ->
                if (mode.isBuiltInDefault || !mode.embedInSystemModes) {
                    mode.systemZenRuleId?.let { oldId ->
                        runCatching { nm.removeAutomaticZenRule(oldId) }
                    }
                    mode.copy(systemZenRuleId = null)
                } else {
                    val condUri = buildConditionUri(appContext, mode.id)
                    validConditionUris += condUri.toString()
                    val zenRule = buildZenRule(appContext, mode, condUri)

                    val existingId = mode.systemZenRuleId?.takeIf { existingSystemRules.containsKey(it) }
                        ?: uriToRuleId[condUri.toString()]

                    val finalRuleId = if (existingId != null) {
                        val ok = runCatching { nm.updateAutomaticZenRule(existingId, zenRule) }
                            .getOrDefault(false)
                        if (ok) existingId else nm.addAutomaticZenRule(zenRule)
                    } else {
                        nm.addAutomaticZenRule(zenRule)
                    }

                    if (!finalRuleId.isNullOrBlank()) syncedCount++
                    mode.copy(systemZenRuleId = finalRuleId)
                }
            }

            // 清理已被刪除的舊模式規則
            existingSystemRules.forEach { (ruleId, rule) ->
                val uriStr = rule?.conditionId?.toString().orEmpty()
                if (uriStr.contains("${appContext.packageName}/focus/") && uriStr !in validConditionUris) {
                    runCatching { nm.removeAutomaticZenRule(ruleId) }
                }
            }

            repo.updateState { it.copy(focusModes = updatedModes) }
            pushActiveModeStateToSystem(appContext, state.activeFocusModeId)
            syncedCount
        }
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
     * 即使 App 完全沒在背景執行，Android 系統也會直接喚醒 Receiver 進入此方法秒換桌布！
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
        repo.recordSystemSignal("Pixel 系統模式切換：$label (狀態碼=$status)")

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
                    // 若為其他系統規則名稱，嘗試用關鍵字對應表匹配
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
                    // 檢查是否還有另一個嵌入模式處於開啟狀態，否則立刻還原「日常預設」桌布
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
     * 由 NotificationListenerService.onInterruptionFilterChanged 即時呼叫，雙重保障 0 漏接。
     */
    suspend fun onSystemInterruptionFilterChanged(context: Context, currentFilter: Int) {
        val elapsedSinceAppDnd = SystemClock.elapsedRealtime() - FocusModeManager.lastAppDndChangeElapsedMs
        val elapsedSinceZenPush = SystemClock.elapsedRealtime() - lastAppZenPushElapsedMs
        if (elapsedSinceAppDnd < 2600L || elapsedSinceZenPush < 2600L) return

        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        val state = repo.getSnapshot()
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 1. 優先檢查是否有某一個嵌入 Pixel 系統的專注模式正處於 STATE_TRUE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && nm.isNotificationPolicyAccessGranted) {
            val activeEmbedded = findCurrentlyActiveEmbeddedMode(nm, state.focusModes, excludeId = null)
            if (activeEmbedded != null) {
                if (state.activeFocusModeId != activeEmbedded.id) {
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

        // 2. 若無特定嵌入規則啟用，依「系統勿擾雙向同步」開關決定是否連動
        if (!state.syncWithSystemDnd) return

        val systemDndIsActive = currentFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            currentFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN

        if (systemDndIsActive && state.activeFocusModeId == "default") {
            val preferredMode = if (currentFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS) {
                // Pixel 就寢時間預設為僅允許鬧鐘 -> 優先對應睡眠模式！
                state.focusModes.firstOrNull { it.id == "sleep" }
                    ?: state.focusModes.firstOrNull { !it.isBuiltInDefault && it.dndMode == DndFilterMode.ALARMS }
            } else {
                null
            } ?: state.focusModes.firstOrNull {
                !it.isBuiltInDefault && it.dndMode != DndFilterMode.ALL && it.dndMode != DndFilterMode.UNCHANGED
            }

            if (preferredMode != null) {
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = preferredMode.id,
                    source = "Pixel 控制中心勿擾即時同步",
                    pushToSystemZenRules = false,
                    applyRawDndFilter = false
                )
            }
        } else if (!systemDndIsActive && state.activeFocusModeId != "default") {
            FocusModeManager.activateFocusMode(
                context = appContext,
                focusModeId = "default",
                source = "Pixel 控制中心關閉勿擾自動還原",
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

                val keywords = mapping.keywordsCsv.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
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
        return modes.firstOrNull { mode ->
            if (mode.isBuiltInDefault || mode.id == excludeId) return@firstOrNull false
            val rid = mode.systemZenRuleId ?: return@firstOrNull false
            val ruleState = runCatching { nm.getAutomaticZenRuleState(rid) }
                .getOrDefault(Condition.STATE_FALSE)
            ruleState == Condition.STATE_TRUE
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun buildZenRule(
        context: Context,
        mode: FocusMode,
        condUri: Uri
    ): AutomaticZenRule {
        val configComponent = ComponentName(context, MainActivity::class.java)
        val filter = interruptionFilterFor(mode.dndMode)
        val policy = zenPolicyFor(mode.dndMode)

        return if (Build.VERSION.SDK_INT >= 35) {
            val effects = ZenDeviceEffects.Builder()
                .setShouldDisplayGrayscale(mode.pixelGrayscale)
                .setShouldDimWallpaper(mode.pixelDimWallpaper)
                .setShouldUseNightMode(mode.pixelDarkTheme)
                .build()

            AutomaticZenRule.Builder(mode.name, condUri)
                .setConfigurationActivity(configComponent)
                .setInterruptionFilter(filter)
                .setZenPolicy(policy)
                .setDeviceEffects(effects)
                .setType(zenRuleTypeFor(mode))
                .setIconResId(R.drawable.ic_tile_focus)
                .setTriggerDescription("Flow 捷徑自動換桌布 • ${mode.dndMode.label}")
                .setManualInvocationAllowed(true)
                .setEnabled(true)
                .build()
        } else {
            AutomaticZenRule(
                mode.name,
                null,
                configComponent,
                condUri,
                policy,
                filter,
                true
            )
        }
    }

    private fun interruptionFilterFor(dnd: DndFilterMode): Int = when (dnd) {
        DndFilterMode.ALL, DndFilterMode.UNCHANGED -> NotificationManager.INTERRUPTION_FILTER_ALL
        DndFilterMode.PRIORITY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
        DndFilterMode.ALARMS -> NotificationManager.INTERRUPTION_FILTER_ALARMS
        DndFilterMode.NONE -> NotificationManager.INTERRUPTION_FILTER_NONE
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun zenPolicyFor(dnd: DndFilterMode): ZenPolicy {
        val builder = ZenPolicy.Builder()
        return when (dnd) {
            DndFilterMode.ALL, DndFilterMode.UNCHANGED -> builder.allowAllSounds().showAllVisualEffects().build()
            DndFilterMode.PRIORITY -> builder
                .allowAlarms(true)
                .allowMedia(true)
                .allowCalls(ZenPolicy.PEOPLE_TYPE_STARRED)
                .allowMessages(ZenPolicy.PEOPLE_TYPE_STARRED)
                .allowReminders(true)
                .allowEvents(true)
                .build()
            DndFilterMode.ALARMS -> builder
                .disallowAllSounds()
                .allowAlarms(true)
                .build()
            DndFilterMode.NONE -> builder
                .disallowAllSounds()
                .hideAllVisualEffects()
                .build()
        }
    }

    @RequiresApi(35)
    private fun zenRuleTypeFor(mode: FocusMode): Int = when (mode.id) {
        "sleep" -> AutomaticZenRule.TYPE_BEDTIME
        "work", "reading" -> AutomaticZenRule.TYPE_IMMERSIVE
        else -> AutomaticZenRule.TYPE_OTHER
    }
}

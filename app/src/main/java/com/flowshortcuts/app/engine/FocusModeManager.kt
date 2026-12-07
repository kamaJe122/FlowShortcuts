package com.flowshortcuts.app.engine

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import com.flowshortcuts.app.MainActivity
import com.flowshortcuts.app.R
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.model.AutomationTriggerType
import com.flowshortcuts.app.model.DndFilterMode
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.receiver.ScheduleAlarmReceiver
import com.flowshortcuts.app.service.FocusTileService

object FocusModeManager {

    @Volatile
    var lastAppDndChangeElapsedMs: Long = 0L
        private set

    /**
     * 切換至指定的專注模式：
     * 1. 套用綁定的主畫面/鎖定畫面桌布
     * 2. 同步切換 Android 系統勿擾模式 (Zen Mode)
     * 3. 套用自動音量（若有設定）
     * 4. 更新狀態列常駐提示與下拉控制中心磁貼
     * 5. 觸發進出場綁定捷徑與自動化規則
     */
    suspend fun activateFocusMode(
        context: Context,
        focusModeId: String,
        source: String,
        triggerLinkedShortcuts: Boolean = true,
        pushToSystemZenRules: Boolean = true,
        applyRawDndFilter: Boolean = true
    ): Result<String> {
        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        val snapshot = repo.getSnapshot()

        val targetMode = snapshot.focusModes.firstOrNull { it.id == focusModeId }
            ?: snapshot.focusModes.firstOrNull { it.id == "default" }
            ?: return Result.failure(IllegalArgumentException("找不到指定的專注模式: $focusModeId"))

        val previousModeId = snapshot.activeFocusModeId
        val previousMode = snapshot.focusModes.firstOrNull { it.id == previousModeId }

        val details = mutableListOf<String>()

        // 1. 更新目前啟用的專注模式 ID
        repo.setActiveFocusModeId(targetMode.id)

        // 2. 更換主畫面 / 鎖定畫面桌布
        val wpResult = WallpaperController.applyFocusModeWallpaper(appContext, targetMode)
        wpResult.onSuccess { msg -> details += msg }
            .onFailure { err -> details += "桌布切換失敗: ${err.message}" }

        // 3. 同步 Pixel / Android 原生「模式 (Modes)」清單與勿擾狀態
        if (pushToSystemZenRules && snapshot.embedModesInAndroidSystem) {
            if (!targetMode.isBuiltInDefault && targetMode.embedInSystemModes && targetMode.systemZenRuleId == null) {
                PixelSystemModesBridge.syncModesToAndroidSystem(appContext)
            }
            PixelSystemModesBridge.pushActiveModeStateToSystem(appContext, targetMode.id)
        }

        if (applyRawDndFilter) {
            // 若已透過嵌入的 Pixel 系統模式規則啟動，僅在切回日常或未嵌入時手動覆寫全域 InterruptionFilter
            val useZenRuleDirectly = pushToSystemZenRules &&
                snapshot.embedModesInAndroidSystem &&
                !targetMode.isBuiltInDefault &&
                targetMode.embedInSystemModes &&
                SystemPermissionHelper.checkAll(appContext).dndGranted

            if (useZenRuleDirectly) {
                details += "已同步點亮 Pixel 系統「${targetMode.name}」模式 (${targetMode.dndMode.label})"
            } else {
                val dndSummary = applySystemDnd(appContext, targetMode.dndMode)
                details += dndSummary
            }
        } else {
            details += "已與 Pixel 系統模式狀態同步 (${targetMode.dndMode.label})"
        }

        // 4. 自動調整音量 (若有設定)
        targetMode.autoVolumePercent?.let { volPercent ->
            val volMsg = setMediaAndRingVolume(appContext, volPercent)
            details += volMsg
        }

        // 5. 更新通知列提示與 Quick Settings Tile
        updateActiveFocusNotification(appContext, targetMode)
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, FocusTileService::class.java)
            )
        }

        val summaryText = details.joinToString("；")
        repo.appendLog(
            source = source,
            title = "已切換至「${targetMode.name}」",
            detail = summaryText,
            success = wpResult.isSuccess
        )

        // 6. 執行進出場捷徑與自動化規則 (防遞迴保護)
        if (triggerLinkedShortcuts && previousModeId != targetMode.id) {
            // 離開舊專注模式的綁定捷徑
            previousMode?.onExitShortcutId?.let { exitScId ->
                ShortcutRunner.runShortcutById(
                    context = appContext,
                    shortcutId = exitScId,
                    source = "離開專注(${previousMode.name})",
                    allowFocusSwitch = false
                )
            }
            // 進入新專注模式的綁定捷徑
            targetMode.onEnterShortcutId?.let { enterScId ->
                ShortcutRunner.runShortcutById(
                    context = appContext,
                    shortcutId = enterScId,
                    source = "進入專注(${targetMode.name})",
                    allowFocusSwitch = false
                )
            }

            // 檢查自動化規則：FOCUS_EXIT 與 FOCUS_ENTER
            val latestState = repo.getSnapshot()
            latestState.automations.filter { it.enabled }.forEach { rule ->
                val matchedExit = rule.triggerType == AutomationTriggerType.FOCUS_EXIT &&
                    rule.targetFocusModeId == previousModeId
                val matchedEnter = rule.triggerType == AutomationTriggerType.FOCUS_ENTER &&
                    rule.targetFocusModeId == targetMode.id

                if (matchedExit || matchedEnter) {
                    rule.runShortcutId?.let { scId ->
                        ShortcutRunner.runShortcutById(
                            context = appContext,
                            shortcutId = scId,
                            source = "自動化：${rule.name}",
                            allowFocusSwitch = false
                        )
                    }
                }
            }
        }

        return Result.success(summaryText)
    }

    fun applySystemDnd(context: Context, dndMode: DndFilterMode): String {
        if (dndMode == DndFilterMode.UNCHANGED) {
            return "勿擾狀態維持不變"
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            return "尚未開啟勿擾存取權（已略過系統勿擾切換）"
        }

        val filter = when (dndMode) {
            DndFilterMode.ALL -> NotificationManager.INTERRUPTION_FILTER_ALL
            DndFilterMode.PRIORITY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
            DndFilterMode.ALARMS -> NotificationManager.INTERRUPTION_FILTER_ALARMS
            DndFilterMode.NONE -> NotificationManager.INTERRUPTION_FILTER_NONE
            DndFilterMode.UNCHANGED -> return "勿擾狀態維持不變"
        }

        return runCatching {
            lastAppDndChangeElapsedMs = android.os.SystemClock.elapsedRealtime()
            nm.setInterruptionFilter(filter)
            "系統通知設為「${dndMode.label}」"
        }.getOrElse { "切換勿擾失敗: ${it.message}" }
    }

    private fun setMediaAndRingVolume(context: Context, percent: Int): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val clamped = percent.coerceIn(0, 100)
        return runCatching {
            val maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val targetMusic = ((maxMusic * clamped) / 100f).toInt().coerceIn(0, maxMusic)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, targetMusic, 0)
            "媒體音量已調至 $clamped%"
        }.getOrElse { "音量調整略過" }
    }

    private fun updateActiveFocusNotification(context: Context, mode: FocusMode) {
        NotificationChannels.ensureCreated(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (mode.isBuiltInDefault || mode.id == "default") {
            nm.cancel(NotificationChannels.NOTIF_ID_ACTIVE_FOCUS)
            return
        }

        if (!SystemPermissionHelper.checkAll(context).notificationsGranted) {
            return
        }

        val openAppIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endFocusIntent = PendingIntent.getBroadcast(
            context,
            101,
            Intent(context, ScheduleAlarmReceiver::class.java).apply {
                action = ScheduleAlarmReceiver.ACTION_DEACTIVATE_FOCUS
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_FOCUS_STATUS)
            .setSmallIcon(R.drawable.ic_tile_focus)
            .setContentTitle("專注模式啟用中：${mode.name}")
            .setContentText("${mode.dndMode.label} ・ ${WallpaperController.describeSource(mode.homeWallpaperUri)}")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "結束專注（還原日常桌布）", endFocusIntent)
            .build()

        runCatching {
            nm.notify(NotificationChannels.NOTIF_ID_ACTIVE_FOCUS, notification)
        }
    }
}

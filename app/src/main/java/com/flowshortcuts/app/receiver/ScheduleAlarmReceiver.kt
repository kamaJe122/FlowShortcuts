package com.flowshortcuts.app.receiver

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.engine.FocusModeManager
import com.flowshortcuts.app.engine.PixelSystemModesBridge
import com.flowshortcuts.app.engine.ScheduleCoordinator
import com.flowshortcuts.app.engine.ShortcutRunner
import com.flowshortcuts.app.service.AutomationMonitorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ScheduleAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val ruleId = intent.getStringExtra(NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_ID)
                            val status = intent.getIntExtra(
                                NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_STATUS,
                                NotificationManager.AUTOMATIC_RULE_STATUS_UNKNOWN
                            )
                            PixelSystemModesBridge.handleSystemZenRuleStatusChanged(
                                context = appContext,
                                ruleId = ruleId,
                                status = status
                            )
                        }
                    }

                    NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED,
                    NotificationManager.ACTION_CONSOLIDATED_NOTIFICATION_POLICY_CHANGED -> {
                        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        PixelSystemModesBridge.onSystemInterruptionFilterChanged(
                            context = appContext,
                            currentFilter = nm.currentInterruptionFilter
                        )
                    }

                    NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED -> {
                        // 使用者剛開啟「模式/勿擾存取權」時，自動將專注模式嵌入註冊進 Pixel 系統模式選單！
                        PixelSystemModesBridge.syncModesToAndroidSystem(appContext)
                    }

                    ACTION_EVALUATE_SCHEDULES -> {
                        ScheduleCoordinator.evaluateCurrentSchedules(
                            context = appContext,
                            source = "專注排程自動切換",
                            revertIfNoneActive = true
                        )
                    }

                    ACTION_DEACTIVATE_FOCUS -> {
                        FocusModeManager.activateFocusMode(
                            context = appContext,
                            focusModeId = "default",
                            source = "通知列快速還原"
                        )
                    }

                    ACTION_RUN_TIME_AUTOMATION -> {
                        val ruleId = intent.getStringExtra(EXTRA_AUTOMATION_ID)
                        if (!ruleId.isNullOrBlank()) {
                            val repo = AppRepository.getInstance(appContext)
                            val state = repo.getSnapshot()
                            val rule = state.automations.firstOrNull { it.id == ruleId && it.enabled }
                            if (rule != null) {
                                rule.applyFocusModeId?.let { focusId ->
                                    FocusModeManager.activateFocusMode(
                                        context = appContext,
                                        focusModeId = focusId,
                                        source = "時間自動化：${rule.name}"
                                    )
                                }
                                rule.runShortcutId?.let { scId ->
                                    ShortcutRunner.runShortcutById(
                                        context = appContext,
                                        shortcutId = scId,
                                        source = "時間自動化：${rule.name}"
                                    )
                                }
                            }
                        }
                        ScheduleCoordinator.syncAllAlarms(appContext)
                    }

                    ACTION_LOCATION_UPDATED -> {
                        val loc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(
                                android.location.LocationManager.KEY_LOCATION_CHANGED,
                                android.location.Location::class.java
                            )
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(android.location.LocationManager.KEY_LOCATION_CHANGED)
                        }
                        if (loc != null) {
                            val label = com.flowshortcuts.app.engine.LocationScheduleEngine
                                .reverseGeocodeLabel(appContext, loc.latitude, loc.longitude)
                            AppRepository.getInstance(appContext)
                                .saveLastKnownLocation(loc.latitude, loc.longitude, label)
                            ScheduleCoordinator.evaluateCurrentSchedules(
                                context = appContext,
                                source = "即時定位自動確認",
                                revertIfNoneActive = true,
                                overrideLat = loc.latitude,
                                overrideLon = loc.longitude
                            )
                        }
                    }

                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_LOCKED_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED,
                    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                        PixelSystemModesBridge.syncModesToAndroidSystem(appContext)
                        ScheduleCoordinator.evaluateCurrentSchedules(
                            context = appContext,
                            source = "系統時間/開機同步",
                            revertIfNoneActive = false
                        )
                        val state = AppRepository.getInstance(appContext).getSnapshot()
                        if (state.backgroundMonitorEnabled) {
                            AutomationMonitorService.start(appContext)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_EVALUATE_SCHEDULES = "com.flowshortcuts.app.ACTION_EVALUATE_SCHEDULES"
        const val ACTION_LOCATION_UPDATED = "com.flowshortcuts.app.ACTION_LOCATION_UPDATED"
        const val ACTION_RUN_TIME_AUTOMATION = "com.flowshortcuts.app.ACTION_RUN_TIME_AUTOMATION"
        const val ACTION_DEACTIVATE_FOCUS = "com.flowshortcuts.app.ACTION_DEACTIVATE_FOCUS"
        const val EXTRA_AUTOMATION_ID = "extra_automation_id"
    }
}

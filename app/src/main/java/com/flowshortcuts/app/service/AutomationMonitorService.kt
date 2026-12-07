package com.flowshortcuts.app.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.flowshortcuts.app.MainActivity
import com.flowshortcuts.app.R
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.engine.FocusModeManager
import com.flowshortcuts.app.engine.NotificationChannels
import com.flowshortcuts.app.engine.ShortcutRunner
import com.flowshortcuts.app.model.AutomationRule
import com.flowshortcuts.app.model.AutomationTriggerType
import com.flowshortcuts.app.model.DndFilterMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AutomationMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastBatteryAboveThresholdMap = mutableMapOf<String, Boolean>()

    private val dynamicReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            serviceScope.launch {
                handleSystemEvent(action, intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.ensureCreated(this)

        val openPi = PendingIntent.getActivity(
            this,
            202,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, NotificationChannels.CHANNEL_AUTOMATION_MONITOR)
            .setSmallIcon(R.drawable.ic_tile_focus)
            .setContentTitle("Flow 自動化背景監聽運行中")
            .setContentText("即時偵測充電、電量與系統勿擾連動切換桌布")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NotificationChannels.NOTIF_ID_MONITOR_SERVICE,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NotificationChannels.NOTIF_ID_MONITOR_SERVICE, notification)
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            dynamicReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private suspend fun handleSystemEvent(action: String, intent: Intent) {
        val repo = AppRepository.getInstance(applicationContext)
        val state = repo.getSnapshot()

        when (action) {
            Intent.ACTION_POWER_CONNECTED -> {
                state.automations.filter {
                    it.enabled && it.triggerType == AutomationTriggerType.CHARGER_CONNECTED
                }.forEach { executeAutomationRule(it) }
            }

            Intent.ACTION_POWER_DISCONNECTED -> {
                state.automations.filter {
                    it.enabled && it.triggerType == AutomationTriggerType.CHARGER_DISCONNECTED
                }.forEach { executeAutomationRule(it) }
            }

            Intent.ACTION_BATTERY_CHANGED -> {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level < 0 || scale <= 0) return
                val pct = ((level * 100f) / scale).toInt()

                state.automations.filter {
                    it.enabled && it.triggerType == AutomationTriggerType.BATTERY_LOW
                }.forEach { rule ->
                    val wasAbove = lastBatteryAboveThresholdMap[rule.id] ?: true
                    val isBelowNow = pct < rule.batteryThreshold
                    lastBatteryAboveThresholdMap[rule.id] = !isBelowNow
                    // 僅於電量從高於門檻「首次跌破」時觸發一次，避免重複執行
                    if (wasAbove && isBelowNow) {
                        executeAutomationRule(rule)
                    }
                }
            }

            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
                // 排除 App 自己剛剛主動切換勿擾所產生的系統廣播 (2.5 秒防抖)
                val elapsedSinceAppChange =
                    SystemClock.elapsedRealtime() - FocusModeManager.lastAppDndChangeElapsedMs
                if (elapsedSinceAppChange < 2500L) return

                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val currentFilter = nm.currentInterruptionFilter
                val systemDndIsActive = currentFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                    currentFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN

                // 1. 若開啟「系統勿擾雙向連動專注桌布」
                if (state.syncWithSystemDnd) {
                    if (systemDndIsActive && state.activeFocusModeId == "default") {
                        // 使用者手動從下拉選單打開勿擾 -> 自動切換至第一個設定為勿擾的專注模式 (預設為工作或睡眠)
                        val matchMode = state.focusModes.firstOrNull {
                            !it.isBuiltInDefault && (
                                it.dndMode == DndFilterMode.PRIORITY ||
                                    it.dndMode == DndFilterMode.ALARMS ||
                                    it.dndMode == DndFilterMode.NONE
                                )
                        }
                        if (matchMode != null) {
                            FocusModeManager.activateFocusMode(
                                context = applicationContext,
                                focusModeId = matchMode.id,
                                source = "系統勿擾雙向同步"
                            )
                        }
                    } else if (!systemDndIsActive && state.activeFocusModeId != "default") {
                        FocusModeManager.activateFocusMode(
                            context = applicationContext,
                            focusModeId = "default",
                            source = "系統關閉勿擾同步還原"
                        )
                    }
                }

                // 2. 執行 SYSTEM_DND_CHANGED 自動化規則
                state.automations.filter {
                    it.enabled &&
                        it.triggerType == AutomationTriggerType.SYSTEM_DND_CHANGED &&
                        it.whenSystemDndOn == systemDndIsActive
                }.forEach { executeAutomationRule(it) }
            }
        }
    }

    private suspend fun executeAutomationRule(rule: AutomationRule) {
        rule.applyFocusModeId?.let { focusId ->
            FocusModeManager.activateFocusMode(
                context = applicationContext,
                focusModeId = focusId,
                source = "自動化：${rule.name}"
            )
        }
        rule.runShortcutId?.let { scId ->
            ShortcutRunner.runShortcutById(
                context = applicationContext,
                shortcutId = scId,
                source = "自動化：${rule.name}"
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(dynamicReceiver) }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, AutomationMonitorService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AutomationMonitorService::class.java)
            runCatching {
                context.applicationContext.stopService(intent)
            }
        }
    }
}

package com.flowshortcuts.app

import android.app.Application
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.engine.NotificationChannels
import com.flowshortcuts.app.engine.PixelSystemModesBridge
import com.flowshortcuts.app.engine.ScheduleCoordinator
import com.flowshortcuts.app.service.AutomationMonitorService
import com.flowshortcuts.app.service.ScheduleCheckWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FlowShortcutsApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.ensureCreated(this)
        ScheduleCheckWorker.enqueuePeriodicGuardian(this)

        appScope.launch {
            PixelSystemModesBridge.syncModesToAndroidSystem(this@FlowShortcutsApp)
            ScheduleCoordinator.syncAllAlarms(this@FlowShortcutsApp)
            val state = AppRepository.getInstance(this@FlowShortcutsApp).getSnapshot()
            if (state.backgroundMonitorEnabled) {
                AutomationMonitorService.start(this@FlowShortcutsApp)
            }
        }
    }
}

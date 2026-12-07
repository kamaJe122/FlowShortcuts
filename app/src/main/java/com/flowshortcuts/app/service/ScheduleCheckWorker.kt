package com.flowshortcuts.app.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.flowshortcuts.app.engine.ScheduleCoordinator
import java.util.concurrent.TimeUnit

class ScheduleCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        ScheduleCoordinator.evaluateCurrentSchedules(
            context = applicationContext,
            source = "背景定期巡檢",
            revertIfNoneActive = false
        )
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "flow_schedule_periodic_guardian"

        fun enqueuePeriodicGuardian(context: Context) {
            val request = PeriodicWorkRequestBuilder<ScheduleCheckWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}

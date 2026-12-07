package com.flowshortcuts.app.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.flowshortcuts.app.data.AppRepository
import com.flowshortcuts.app.model.AutomationRule
import com.flowshortcuts.app.model.AutomationTriggerType
import com.flowshortcuts.app.model.FocusSchedule
import com.flowshortcuts.app.receiver.ScheduleAlarmReceiver
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object ScheduleCoordinator {

    private const val REQ_NEXT_FOCUS_TRANSITION = 7001

    /**
     * 重新計算所有「專注模式排程」與「特定時間自動化」的下一次觸發時間，並向 AlarmManager 註冊精準鬧鐘。
     */
    suspend fun syncAllAlarms(context: Context) {
        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        val state = repo.getSnapshot()
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = LocalDateTime.now()

        // 1. 專注模式排程：找出最近一個即將到來的「開始」或「結束」時間點
        val enabledSchedules = state.schedules.filter { it.enabled && it.daysOfWeek.isNotEmpty() }
        val focusAlarmPi = PendingIntent.getBroadcast(
            appContext,
            REQ_NEXT_FOCUS_TRANSITION,
            Intent(appContext, ScheduleAlarmReceiver::class.java).apply {
                action = ScheduleAlarmReceiver.ACTION_EVALUATE_SCHEDULES
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextTransition = findEarliestFocusTransitionAfter(enabledSchedules, now)
        if (nextTransition != null) {
            val triggerMillis = nextTransition.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            scheduleExactSafely(am, triggerMillis, focusAlarmPi)
        } else {
            am.cancel(focusAlarmPi)
        }

        // 2. 特定時間自動化規則 (TIME_OF_DAY)
        state.automations.filter { it.triggerType == AutomationTriggerType.TIME_OF_DAY }.forEach { rule ->
            val reqCode = 90000 + (rule.id.hashCode() and 0x7FFFF)
            val rulePi = PendingIntent.getBroadcast(
                appContext,
                reqCode,
                Intent(appContext, ScheduleAlarmReceiver::class.java).apply {
                    action = ScheduleAlarmReceiver.ACTION_RUN_TIME_AUTOMATION
                    putExtra(ScheduleAlarmReceiver.EXTRA_AUTOMATION_ID, rule.id)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            if (rule.enabled && rule.daysOfWeek.isNotEmpty()) {
                val nextRun = findNextTimeAutomationOccurrence(rule, now)
                if (nextRun != null) {
                    val millis = nextRun.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    scheduleExactSafely(am, millis, rulePi)
                }
            } else {
                am.cancel(rulePi)
            }
        }
    }

    /**
     * 評估「當下時間」是否處於某個啟用中的專注模式排程區間，並自動套用對應專注模式（或於結束時還原日常）。
     */
    suspend fun evaluateCurrentSchedules(
        context: Context,
        source: String,
        revertIfNoneActive: Boolean
    ) {
        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        val state = repo.getSnapshot()
        val now = LocalDateTime.now()

        val enabledSchedules = state.schedules.filter { it.enabled && it.daysOfWeek.isNotEmpty() }
        val activeMatches = enabledSchedules
            .mapNotNull { sched ->
                val startedAt = activeWindowStart(sched, now)
                if (startedAt != null) sched to startedAt else null
            }
            .sortedByDescending { it.second } // 若多組重疊，以最近剛開始的排程優先

        if (activeMatches.isNotEmpty()) {
            val winningSchedule = activeMatches.first().first
            if (state.activeFocusModeId != winningSchedule.focusModeId) {
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = winningSchedule.focusModeId,
                    source = "$source（${winningSchedule.name}）"
                )
            }
        } else if (revertIfNoneActive && state.activeFocusModeId != "default") {
            // 排程結束時間到達，且當下無其他生效中排程 -> 自動切回日常預設模式與日常桌布
            val anyRevertEnabled = enabledSchedules.any { it.revertToDefaultOnEnd }
            if (anyRevertEnabled) {
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = "default",
                    source = "$source（排程結束還原日常）"
                )
            }
        }

        // 重新排定下一個邊界鬧鐘
        syncAllAlarms(appContext)
    }

    /**
     * 若 now 落在 schedule 的生效區間內，回傳該次區間的實際開始時間；否則回傳 null。
     */
    fun activeWindowStart(schedule: FocusSchedule, now: LocalDateTime): LocalDateTime? {
        if (!schedule.enabled || schedule.daysOfWeek.isEmpty()) return null
        val start = LocalTime.of(schedule.startHour, schedule.startMinute)
        val end = LocalTime.of(schedule.endHour, schedule.endMinute)
        val nowTime = now.toLocalTime()

        return when {
            start < end -> {
                // 同日排程，例如 09:00 ~ 18:00
                if (now.dayOfWeek.value in schedule.daysOfWeek &&
                    !nowTime.isBefore(start) &&
                    nowTime.isBefore(end)
                ) {
                    LocalDateTime.of(now.toLocalDate(), start)
                } else {
                    null
                }
            }

            start > end -> {
                // 跨午夜排程，例如 23:00 ~ 07:00
                if (!nowTime.isBefore(start) && now.dayOfWeek.value in schedule.daysOfWeek) {
                    LocalDateTime.of(now.toLocalDate(), start)
                } else if (nowTime.isBefore(end) &&
                    now.minusDays(1).dayOfWeek.value in schedule.daysOfWeek
                ) {
                    LocalDateTime.of(now.toLocalDate().minusDays(1), start)
                } else {
                    null
                }
            }

            else -> {
                // 起訖相同視為該星期全天 24 小時
                if (now.dayOfWeek.value in schedule.daysOfWeek) {
                    LocalDateTime.of(now.toLocalDate(), start)
                } else {
                    null
                }
            }
        }
    }

    fun describeNextTransitionSummary(schedules: List<FocusSchedule>): String {
        val enabled = schedules.filter { it.enabled && it.daysOfWeek.isNotEmpty() }
        if (enabled.isEmpty()) return "目前尚未開啟自動排程"
        val now = LocalDateTime.now()
        val next = findEarliestFocusTransitionAfter(enabled, now)
            ?: return "目前無即將觸發的排程"
        val fmt = DateTimeFormatter.ofPattern("MM/dd HH:mm")
        return "下次自動切換時間：${next.format(fmt)}"
    }

    private fun findEarliestFocusTransitionAfter(
        schedules: List<FocusSchedule>,
        now: LocalDateTime
    ): LocalDateTime? {
        val candidates = mutableListOf<LocalDateTime>()
        val baseDate = now.toLocalDate().minusDays(1)

        for (sched in schedules) {
            val startT = LocalTime.of(sched.startHour, sched.startMinute)
            val endT = LocalTime.of(sched.endHour, sched.endMinute)
            val overnight = startT >= endT

            for (dayOffset in 0L..8L) {
                val date = baseDate.plusDays(dayOffset)
                if (date.dayOfWeek.value in sched.daysOfWeek) {
                    val startDt = LocalDateTime.of(date, startT)
                    val endDt = if (overnight) {
                        LocalDateTime.of(date.plusDays(1), endT)
                    } else {
                        LocalDateTime.of(date, endT)
                    }
                    if (startDt.isAfter(now)) candidates += startDt
                    if (endDt.isAfter(now)) candidates += endDt
                }
            }
        }
        return candidates.minOrNull()
    }

    private fun findNextTimeAutomationOccurrence(
        rule: AutomationRule,
        now: LocalDateTime
    ): LocalDateTime? {
        val targetTime = LocalTime.of(rule.hour, rule.minute)
        val today = now.toLocalDate()
        for (offset in 0L..7L) {
            val date = today.plusDays(offset)
            if (date.dayOfWeek.value in rule.daysOfWeek) {
                val candidate = LocalDateTime.of(date, targetTime)
                if (candidate.isAfter(now)) return candidate
            }
        }
        return null
    }

    private fun scheduleExactSafely(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        operation: PendingIntent
    ) {
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
        if (canExact) {
            runCatching {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    operation
                )
            }.onFailure {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    operation
                )
            }
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                operation
            )
        }
    }
}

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
import com.flowshortcuts.app.model.ScheduleTriggerMode
import com.flowshortcuts.app.receiver.ScheduleAlarmReceiver
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object ScheduleCoordinator {

    private const val REQ_NEXT_FOCUS_TRANSITION = 7001

    /** 離開定位圍欄時的防抖緩衝公尺數，避免在邊界處因 GPS 微幅飄移反覆切換桌布 */
    private const val EXIT_HYSTERESIS_METERS = 45f

    /**
     * 重新計算所有「時間 / 時間+定位 排程」與「特定時間自動化」的下一次觸發時間，
     * 並同步註冊或取消系統背景定位位移更新。
     */
    suspend fun syncAllAlarms(context: Context) {
        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        val state = repo.getSnapshot()
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = LocalDateTime.now()

        // 1. 含時間條件的專注排程：找出最近一個即將到來的開始或結束時間點
        val enabledTimeSchedules = state.schedules.filter {
            it.enabled && it.usesTime && it.daysOfWeek.isNotEmpty()
        }
        val focusAlarmPi = PendingIntent.getBroadcast(
            appContext,
            REQ_NEXT_FOCUS_TRANSITION,
            Intent(appContext, ScheduleAlarmReceiver::class.java).apply {
                action = ScheduleAlarmReceiver.ACTION_EVALUATE_SCHEDULES
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextTransition = findEarliestFocusTransitionAfter(enabledTimeSchedules, now)
        if (nextTransition != null) {
            val triggerMillis = nextTransition.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            scheduleExactSafely(am, triggerMillis, focusAlarmPi)
        } else {
            am.cancel(focusAlarmPi)
        }

        // 2. 同步系統背景定位位移監聽訂閱 (若有啟用中的定位排程)
        LocationScheduleEngine.syncSystemLocationSubscription(appContext)

        // 3. 特定時間自動化規則 (TIME_OF_DAY)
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
     * 綜合評估「當下時間」與「即時 GPS 定位座標」是否命中任何啟用中的排程（時間 / 即時定位 / 時間+定位），
     * 並自動確認切換至對應專注模式（或於離開範圍 / 結束時間到達時自動還原日常預設）。
     *
     * @return 本次確認與切換的人類可讀摘要
     */
    suspend fun evaluateCurrentSchedules(
        context: Context,
        source: String,
        revertIfNoneActive: Boolean,
        overrideLat: Double? = null,
        overrideLon: Double? = null
    ): String {
        val appContext = context.applicationContext
        val repo = AppRepository.getInstance(appContext)
        var state = repo.getSnapshot()
        val now = LocalDateTime.now()

        val enabledSchedules = state.schedules.filter { it.enabled }

        // 若有啟用定位排程且尚未傳入最新座標，且上次定位超過 2 分鐘，主動抓取一次即時定位！
        var currentLat = overrideLat ?: state.lastKnownLat
        var currentLon = overrideLon ?: state.lastKnownLon
        val locationStale = (System.currentTimeMillis() - state.lastLocationCheckMillis) > 120_000L

        if (overrideLat == null &&
            enabledSchedules.any { it.usesLocation && it.hasValidCoordinates } &&
            (currentLat == null || currentLon == null || locationStale) &&
            SystemPermissionHelper.hasForegroundLocation(appContext)
        ) {
            LocationScheduleEngine.fetchCurrentLocation(appContext).onSuccess { snap ->
                currentLat = snap.latitude
                currentLon = snap.longitude
                state = repo.getSnapshot()
            }
        }

        data class MatchedScheduleCandidate(
            val schedule: FocusSchedule,
            val priorityTier: Int,
            val distanceMeters: Float,
            val startedAt: LocalDateTime
        )

        val matches = enabledSchedules.mapNotNull { sched ->
            val currentlyActiveForMode = state.activeFocusModeId == sched.focusModeId
            val timeStart = if (sched.usesTime) activeWindowStart(sched, now) else now
            if (sched.usesTime && timeStart == null) return@mapNotNull null

            var dist = Float.MAX_VALUE
            if (sched.usesLocation) {
                val tLat = sched.latitude ?: return@mapNotNull null
                val tLon = sched.longitude ?: return@mapNotNull null
                val cLat = currentLat ?: return@mapNotNull null
                val cLon = currentLon ?: return@mapNotNull null
                dist = LocationScheduleEngine.distanceMetersBetween(cLat, cLon, tLat, tLon)
                val effectiveRadius = sched.radiusMeters.toFloat() +
                    if (currentlyActiveForMode) EXIT_HYSTERESIS_METERS else 0f
                if (dist > effectiveRadius) return@mapNotNull null
            }

            val tier = when (sched.triggerMode) {
                ScheduleTriggerMode.TIME_AND_LOCATION -> 3
                ScheduleTriggerMode.LOCATION_ONLY -> 2
                ScheduleTriggerMode.TIME_ONLY -> 1
            }
            MatchedScheduleCandidate(
                schedule = sched,
                priorityTier = tier,
                distanceMeters = dist,
                startedAt = timeStart ?: now
            )
        }.sortedWith(
            compareByDescending<MatchedScheduleCandidate> { it.priorityTier }
                .thenBy { it.distanceMeters }
                .thenByDescending { it.startedAt }
        )

        val resultSummary: String

        if (matches.isNotEmpty()) {
            val winner = matches.first()
            val sched = winner.schedule
            val targetModeName = state.focusModes.firstOrNull { it.id == sched.focusModeId }?.name
                ?: sched.focusModeId
            val distSuffix = if (sched.usesLocation && winner.distanceMeters < Float.MAX_VALUE) {
                "（距「${sched.locationName.ifBlank { sched.name }}」${winner.distanceMeters.toInt()} 公尺）"
            } else {
                ""
            }

            if (state.activeFocusModeId != sched.focusModeId) {
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = sched.focusModeId,
                    source = "$source（${sched.name}）"
                )
                resultSummary = "已命中排程「${sched.name}」$distSuffix → 自動切換至「$targetModeName」"
            } else {
                resultSummary = "目前符合排程「${sched.name}」$distSuffix → 維持「$targetModeName」啟用中"
            }
        } else if (revertIfNoneActive && state.activeFocusModeId != "default") {
            val anyRevertEnabled = enabledSchedules.any { it.revertToDefaultOnEnd }
            if (anyRevertEnabled) {
                FocusModeManager.activateFocusMode(
                    context = appContext,
                    focusModeId = "default",
                    source = "$source（離開排程範圍/時段還原日常）"
                )
                resultSummary = "目前已不在任何啟用中的排程時段或定位範圍內 → 自動還原至「日常預設」"
            } else {
                resultSummary = "目前未命中任何排程，保留現有專注狀態"
            }
        } else {
            val activeName = state.focusModes.firstOrNull { it.id == state.activeFocusModeId }?.name ?: "日常預設"
            resultSummary = "目前位置與時間未命中其他排程（維持：$activeName）"
        }

        syncAllAlarms(appContext)
        return resultSummary
    }

    /**
     * 純函數輔助（亦供單元測試驗證定位與時間複合條件）。
     */
    fun isScheduleMatchedAt(
        schedule: FocusSchedule,
        now: LocalDateTime,
        currentLat: Double?,
        currentLon: Double?,
        isAlreadyActiveMode: Boolean = false
    ): Boolean {
        if (!schedule.enabled) return false
        if (schedule.usesTime && activeWindowStart(schedule, now) == null) return false
        if (schedule.usesLocation) {
            val tLat = schedule.latitude ?: return false
            val tLon = schedule.longitude ?: return false
            val cLat = currentLat ?: return false
            val cLon = currentLon ?: return false
            val dist = LocationScheduleEngine.distanceMetersBetween(cLat, cLon, tLat, tLon)
            val limit = schedule.radiusMeters.toFloat() + if (isAlreadyActiveMode) EXIT_HYSTERESIS_METERS else 0f
            if (dist > limit) return false
        }
        return true
    }

    /**
     * 若 now 落在 schedule 的時間生效區間內，回傳該次區間的實際開始時間；否則回傳 null。
     */
    fun activeWindowStart(schedule: FocusSchedule, now: LocalDateTime): LocalDateTime? {
        if (!schedule.enabled || schedule.daysOfWeek.isEmpty()) return null
        val start = LocalTime.of(schedule.startHour, schedule.startMinute)
        val end = LocalTime.of(schedule.endHour, schedule.endMinute)
        val nowTime = now.toLocalTime()

        return when {
            start < end -> {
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
                if (now.dayOfWeek.value in schedule.daysOfWeek) {
                    LocalDateTime.of(now.toLocalDate(), start)
                } else {
                    null
                }
            }
        }
    }

    fun describeNextTransitionSummary(schedules: List<FocusSchedule>): String {
        val enabled = schedules.filter { it.enabled }
        if (enabled.isEmpty()) return "目前尚未開啟自動排程"

        val locCount = enabled.count { it.usesLocation && it.hasValidCoordinates }
        val timeEnabled = enabled.filter { it.usesTime && it.daysOfWeek.isNotEmpty() }
        val now = LocalDateTime.now()
        val next = findEarliestFocusTransitionAfter(timeEnabled, now)

        return when {
            next != null && locCount > 0 -> {
                val fmt = DateTimeFormatter.ofPattern("MM/dd HH:mm")
                "下次時間切換：${next.format(fmt)} • 定位排程監測中 ($locCount 組)"
            }
            next != null -> {
                val fmt = DateTimeFormatter.ofPattern("MM/dd HH:mm")
                "下次自動切換時間：${next.format(fmt)}"
            }
            locCount > 0 -> "即時定位排程監測中（共 $locCount 組地點圍欄）"
            else -> "目前無即將觸發的排程"
        }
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

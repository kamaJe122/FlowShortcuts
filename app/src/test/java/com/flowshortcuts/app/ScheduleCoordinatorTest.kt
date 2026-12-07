package com.flowshortcuts.app

import com.flowshortcuts.app.engine.ScheduleCoordinator
import com.flowshortcuts.app.model.AppPersistedState
import com.flowshortcuts.app.model.FocusSchedule
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class ScheduleCoordinatorTest {

    @Test
    fun weekdaySameDayScheduleMatchesCorrectly() {
        val workSchedule = FocusSchedule(
            name = "平日上班",
            focusModeId = "work",
            startHour = 9,
            startMinute = 0,
            endHour = 18,
            endMinute = 0,
            daysOfWeek = setOf(1, 2, 3, 4, 5), // 週一至週五
            enabled = true
        )

        // 2026-12-07 為星期一
        val mondayMorning = LocalDateTime.of(2026, 12, 7, 10, 30)
        assertNotNull(ScheduleCoordinator.activeWindowStart(workSchedule, mondayMorning))

        val mondayEvening = LocalDateTime.of(2026, 12, 7, 18, 0)
        assertNull(ScheduleCoordinator.activeWindowStart(workSchedule, mondayEvening))

        // 2026-12-06 為星期日
        val sundayMorning = LocalDateTime.of(2026, 12, 6, 10, 30)
        assertNull(ScheduleCoordinator.activeWindowStart(workSchedule, sundayMorning))
    }

    @Test
    fun overnightSleepScheduleSpansMidnightProperly() {
        // 僅設定週五夜晚 (5) 23:00 ~ 隔日週六清晨 07:00
        val sleepSchedule = FocusSchedule(
            name = "週五夜間睡眠",
            focusModeId = "sleep",
            startHour = 23,
            startMinute = 0,
            endHour = 7,
            endMinute = 0,
            daysOfWeek = setOf(5),
            enabled = true
        )

        // 2026-12-11 為星期五 23:30 -> 應命中
        val fridayLate = LocalDateTime.of(2026, 12, 11, 23, 30)
        assertNotNull(ScheduleCoordinator.activeWindowStart(sleepSchedule, fridayLate))

        // 2026-12-12 為星期六 06:15 -> 屬於週五跨午夜睡眠區間，應命中！
        val saturdayEarly = LocalDateTime.of(2026, 12, 12, 6, 15)
        assertNotNull(ScheduleCoordinator.activeWindowStart(sleepSchedule, saturdayEarly))

        // 2026-12-12 星期六 07:01 -> 已過結束時間，不應命中
        val saturdayAfter = LocalDateTime.of(2026, 12, 12, 7, 1)
        assertNull(ScheduleCoordinator.activeWindowStart(sleepSchedule, saturdayAfter))
    }

    @Test
    fun persistedStateSerializesAndDeserializesCleanly() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val original = AppPersistedState()
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<AppPersistedState>(encoded)
        assertEquals(original.focusModes.size, decoded.focusModes.size)
        assertEquals(original.shortcuts.size, decoded.shortcuts.size)
        assertEquals(original.schedules.size, decoded.schedules.size)
        assertEquals(4, decoded.systemModeMappings.size)
        assertEquals(true, decoded.embedModesInAndroidSystem)

        // 確認舊版 v1.0 JSON 升級至 v1.1 時會自動填入預設 Pixel 數位健康對應表
        val legacyJson = """{"activeFocusModeId":"work"}"""
        val upgraded = json.decodeFromString<AppPersistedState>(legacyJson)
        assertEquals("work", upgraded.activeFocusModeId)
        assertEquals(4, upgraded.systemModeMappings.size)
    }
}

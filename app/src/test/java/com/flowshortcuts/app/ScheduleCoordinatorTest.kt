package com.flowshortcuts.app

import com.flowshortcuts.app.engine.LocationScheduleEngine
import com.flowshortcuts.app.engine.ScheduleCoordinator
import com.flowshortcuts.app.model.AppPersistedState
import com.flowshortcuts.app.model.FocusSchedule
import com.flowshortcuts.app.model.ScheduleTriggerMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun locationOnlyScheduleAndExitHysteresisWorkProperly() {
        // 東海高中附近座標 (約 25.0754, 121.4907), 半徑 250 公尺
        val schoolLat = 25.0754
        val schoolLon = 121.4907
        val schoolSchedule = FocusSchedule(
            name = "抵達東海高中",
            focusModeId = "study",
            triggerMode = ScheduleTriggerMode.LOCATION_ONLY,
            locationName = "東海高中",
            latitude = schoolLat,
            longitude = schoolLon,
            radiusMeters = 250,
            enabled = true
        )
        val anyTime = LocalDateTime.of(2026, 12, 8, 14, 0)

        // 1. 距離約 111 公尺 (往北 0.001 度緯度 ≈ 111.2m) -> 範圍內應命中
        val insideLat = schoolLat + 0.0010
        assertTrue(
            ScheduleCoordinator.isScheduleMatchedAt(
                schedule = schoolSchedule,
                now = anyTime,
                currentLat = insideLat,
                currentLon = schoolLon,
                isAlreadyActiveMode = false
            )
        )

        // 2. 距離約 556 公尺 (往北 0.005 度緯度) -> 範圍外不命中
        val outsideLat = schoolLat + 0.0050
        assertFalse(
            ScheduleCoordinator.isScheduleMatchedAt(
                schedule = schoolSchedule,
                now = anyTime,
                currentLat = outsideLat,
                currentLon = schoolLon,
                isAlreadyActiveMode = false
            )
        )

        // 3. 邊界防抖緩衝 (距離約 272 公尺：超過 250m，但小於 250+45=295m)
        val boundaryLat = schoolLat + 0.00245
        val boundaryDist = LocationScheduleEngine.distanceMetersBetween(
            boundaryLat, schoolLon, schoolLat, schoolLon
        )
        assertTrue(boundaryDist in 251f..294f)
        // 未啟用時進入需 <= 250m -> false
        assertFalse(
            ScheduleCoordinator.isScheduleMatchedAt(
                schedule = schoolSchedule,
                now = anyTime,
                currentLat = boundaryLat,
                currentLon = schoolLon,
                isAlreadyActiveMode = false
            )
        )
        // 已啟用該模式時享有 +45m 防抖緩衝 -> true
        assertTrue(
            ScheduleCoordinator.isScheduleMatchedAt(
                schedule = schoolSchedule,
                now = anyTime,
                currentLat = boundaryLat,
                currentLon = schoolLon,
                isAlreadyActiveMode = true
            )
        )
    }

    @Test
    fun timeAndLocationCompositeScheduleRequiresBothConditions() {
        val compositeSchedule = FocusSchedule(
            name = "上課時段在校園",
            focusModeId = "study",
            triggerMode = ScheduleTriggerMode.TIME_AND_LOCATION,
            startHour = 8,
            startMinute = 0,
            endHour = 17,
            endMinute = 0,
            daysOfWeek = setOf(1, 2, 3, 4, 5),
            locationName = "東海高中",
            latitude = 25.0754,
            longitude = 121.4907,
            radiusMeters = 250,
            enabled = true
        )

        // 週二 10:00 且位於校內 -> true
        val tuesdayMorning = LocalDateTime.of(2026, 12, 8, 10, 0)
        assertTrue(
            ScheduleCoordinator.isScheduleMatchedAt(
                schedule = compositeSchedule,
                now = tuesdayMorning,
                currentLat = 25.0756,
                currentLon = 121.4907
            )
        )

        // 位於校內但已是晚上 20:00 -> false
        val tuesdayNight = LocalDateTime.of(2026, 12, 8, 20, 0)
        assertFalse(
            ScheduleCoordinator.isScheduleMatchedAt(
                schedule = compositeSchedule,
                now = tuesdayNight,
                currentLat = 25.0756,
                currentLon = 121.4907
            )
        )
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

        // 確認舊版 v1.0 JSON 升級至 v1.3 時會自動填入預設 Pixel 數位健康對應表與新定位欄位預設值
        val legacyJson = """{"activeFocusModeId":"work"}"""
        val upgraded = json.decodeFromString<AppPersistedState>(legacyJson)
        assertEquals("work", upgraded.activeFocusModeId)
        assertEquals(4, upgraded.systemModeMappings.size)
        assertNull(upgraded.lastKnownLat)
    }
}

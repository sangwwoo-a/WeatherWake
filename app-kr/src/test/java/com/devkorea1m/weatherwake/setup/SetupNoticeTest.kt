package com.devkorea1m.weatherwake.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetupNoticeTest {

    private val allMissing = SetupState(
        hasEnabledAlarm = true, hasWeatherAlarm = true, notificationsOn = false,
        exactAlarmAllowed = false, hasSavedLocation = false, fullScreenAllowed = false,
        batteryExempt = false, missedLastCheck = true
    )

    private fun pick(s: SetupState, snoozed: Map<SetupNotice, Long> = emptyMap()) =
        SetupNotice.pick(s, nowMs = 100L) { snoozed[it] ?: 0L }

    @Test fun `알람이 없는 첫 실행에는 아무것도 안내하지 않는다`() =
        assertNull(pick(allMissing.copy(hasEnabledAlarm = false, hasWeatherAlarm = false)))

    @Test fun `중요한 것부터 하나씩 안내한다`() {
        var s = allMissing
        assertEquals(SetupNotice.NOTIFICATION, pick(s))
        s = s.copy(notificationsOn = true);   assertEquals(SetupNotice.EXACT_ALARM, pick(s))
        s = s.copy(exactAlarmAllowed = true); assertEquals(SetupNotice.LOCATION, pick(s))
        s = s.copy(hasSavedLocation = true);  assertEquals(SetupNotice.FULL_SCREEN, pick(s))
        s = s.copy(fullScreenAllowed = true); assertEquals(SetupNotice.BATTERY, pick(s))
        s = s.copy(batteryExempt = true);     assertNull(pick(s))
    }

    @Test fun `나중에를 누른 안내는 기간이 지날 때까지 건너뛴다`() {
        assertEquals(SetupNotice.EXACT_ALARM, pick(allMissing, mapOf(SetupNotice.NOTIFICATION to 101L)))
        assertEquals(SetupNotice.NOTIFICATION, pick(allMissing, mapOf(SetupNotice.NOTIFICATION to 100L)))
    }

    @Test fun `날씨 연동을 끈 알람만 있으면 위치와 절전은 안내하지 않는다`() = assertNull(
        pick(allMissing.copy(hasWeatherAlarm = false, notificationsOn = true,
            exactAlarmAllowed = true, fullScreenAllowed = true))
    )

    @Test fun `날씨 확인을 놓친 적이 없으면 절전 예외를 안내하지 않는다`() = assertNull(
        pick(allMissing.copy(notificationsOn = true, exactAlarmAllowed = true, hasSavedLocation = true,
            fullScreenAllowed = true, missedLastCheck = false))
    )
}

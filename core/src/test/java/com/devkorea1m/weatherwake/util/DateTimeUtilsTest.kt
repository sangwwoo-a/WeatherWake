package com.devkorea1m.weatherwake.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** 1.2.9 에서 고친 요일 반복·중복 울림이 다시 깨지지 않는지 확인한다. */
class DateTimeUtilsTest {

    private val seoul = ZoneId.of("Asia/Seoul")
    private lateinit var original: TimeZone
    private val weekdays = 0b0111110

    @Before fun setUp() {
        original = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(seoul))
    }

    @After fun tearDown() = TimeZone.setDefault(original)

    private fun ms(s: String) = LocalDateTime.parse(s).atZone(seoul).toInstant().toEpochMilli()

    @Test fun `금요일 알람이 울린 뒤 평일 알람의 다음은 월요일이다`() {
        // 2026-12-25 는 금요일
        assertEquals(
            ms("2026-12-28T07:00:00"),
            DateTimeUtils.nextAlarmTimeMs(7, 0, weekdays, fromMs = ms("2026-12-25T07:01:00"))
        )
    }

    @Test fun `앞당겨 울린 날 원래 시각에 또 울리지 않는다`() {
        assertEquals(
            ms("2026-12-24T07:00:00"),
            DateTimeUtils.nextAlarmTimeMs(7, 0, fromMs = ms("2026-12-23T07:01:00"))
        )
    }

    @Test fun `90분 전 확인 시점에 계산한 알람은 오늘이고 앞당긴 시각도 오늘이다`() {
        val now = ms("2026-12-23T05:30:00")
        assertEquals(ms("2026-12-23T07:00:00"), DateTimeUtils.nextAlarmTimeMs(7, 0, weekdays, fromMs = now))
        assertEquals(ms("2026-12-23T06:30:00"), DateTimeUtils.nextAlarmTimeMs(7, 0, weekdays, 30, now))
    }

    @Test fun `자정 직후 알람은 전날 밤 확인 시점에도 다음 날로 계산된다`() {
        assertEquals(
            ms("2026-12-24T00:30:00"),
            DateTimeUtils.nextAlarmTimeMs(0, 30, fromMs = ms("2026-12-23T23:00:00"))
        )
    }
}

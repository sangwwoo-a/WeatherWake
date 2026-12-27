package com.devkorea1m.weatherwake.util

import com.devkorea1m.weatherwake.data.model.AlarmEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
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

    private fun alarm(hour: Int, minute: Int, days: Int = 0b1111111, mode: Int = AlarmEntity.WEEKLY, anchor: String = "1970-01-01") =
        AlarmEntity(hour = hour, minute = minute, repeatDays = days, repeatMode = mode, repeatAnchor = LocalDate.parse(anchor).toEpochDay())

    /** [from] 뒤로 울리는 날짜를 차례로 [count] 개. 울릴 때마다 앱이 하듯 원래 시각 + 1분부터 다시 찾는다. */
    private fun ringDays(alarm: AlarmEntity, from: String, count: Int): List<String> {
        var at = ms(from)
        return List(count) {
            val ring = DateTimeUtils.nextAlarmTimeMs(alarm, fromMs = at)
            at = ring + 60_000
            java.time.Instant.ofEpochMilli(ring).atZone(seoul).toLocalDate().toString()
        }
    }

    private fun ms(s: String) = LocalDateTime.parse(s).atZone(seoul).toInstant().toEpochMilli()

    @Test fun `금요일 알람이 울린 뒤 평일 알람의 다음은 월요일이다`() {
        // 2026-12-25 는 금요일
        assertEquals(
            ms("2026-12-28T07:00:00"),
            DateTimeUtils.nextAlarmTimeMs(alarm(7, 0, weekdays), fromMs = ms("2026-12-25T07:01:00"))
        )
    }

    @Test fun `앞당겨 울린 날 원래 시각에 또 울리지 않는다`() {
        assertEquals(
            ms("2026-12-24T07:00:00"),
            DateTimeUtils.nextAlarmTimeMs(alarm(7, 0), fromMs = ms("2026-12-23T07:01:00"))
        )
    }

    @Test fun `90분 전 확인 시점에 계산한 알람은 오늘이고 앞당긴 시각도 오늘이다`() {
        val now = ms("2026-12-23T05:30:00")
        assertEquals(ms("2026-12-23T07:00:00"), DateTimeUtils.nextAlarmTimeMs(alarm(7, 0, weekdays), fromMs = now))
        assertEquals(ms("2026-12-23T06:30:00"), DateTimeUtils.nextAlarmTimeMs(alarm(7, 0, weekdays), 30, now))
    }

    @Test fun `자정 직후 알람은 전날 밤 확인 시점에도 다음 날로 계산된다`() {
        assertEquals(
            ms("2026-12-24T00:30:00"),
            DateTimeUtils.nextAlarmTimeMs(alarm(0, 30), fromMs = ms("2026-12-23T23:00:00"))
        )
    }

    private val saturday = 0b1000000

    @Test fun `격주 토요일은 고른 토요일부터 두 주마다 울린다`() {
        // 2027-01-02, 01-09 는 토요일. 해가 바뀌어도 이어진다.
        assertEquals(
            listOf("2027-01-02", "2027-01-16", "2027-01-30", "2027-02-13"),
            ringDays(alarm(7, 20, saturday, AlarmEntity.BIWEEKLY, "2027-01-02"), "2026-12-28T01:00:00", 4)
        )
        assertEquals(
            listOf("2027-01-09", "2027-01-23"),
            ringDays(alarm(7, 20, saturday, AlarmEntity.BIWEEKLY, "2027-01-09"), "2026-12-28T01:00:00", 2)
        )
    }

    @Test fun `격주로 고른 주말은 같은 주의 토요일과 일요일이 이어서 울린다`() {
        assertEquals(
            listOf("2027-01-02", "2027-01-03", "2027-01-16", "2027-01-17"),
            ringDays(alarm(9, 0, 0b1000001, AlarmEntity.BIWEEKLY, "2027-01-02"), "2026-12-28T01:00:00", 4)
        )
    }

    @Test fun `격일은 요일과 상관없이 이틀마다 울린다`() {
        assertEquals(
            listOf("2026-12-29", "2026-12-31", "2027-01-02", "2027-01-04"),
            ringDays(alarm(7, 0, mode = AlarmEntity.EVERY_OTHER_DAY, anchor = "2026-12-29"), "2026-12-28T01:00:00", 4)
        )
    }

    @Test fun `기준 날짜가 오래 지났거나 앞날이어도 차례가 그대로다`() {
        val old = alarm(7, 0, saturday, AlarmEntity.BIWEEKLY, "2026-01-03")
        assertEquals(listOf("2027-01-02"), ringDays(old, "2026-12-28T01:00:00", 1))
        val future = alarm(7, 0, mode = AlarmEntity.EVERY_OTHER_DAY, anchor = "2027-03-01")
        assertEquals(listOf("2026-12-29"), ringDays(future, "2026-12-28T01:00:00", 1))
    }

    @Test fun `격주 알람도 날씨로 앞당긴 시각은 같은 날이다`() {
        val a = alarm(7, 20, saturday, AlarmEntity.BIWEEKLY, "2027-01-02")
        assertEquals(ms("2027-01-02T06:50:00"), DateTimeUtils.nextAlarmTimeMs(a, 30, ms("2027-01-02T05:50:00")))
    }

    @Test fun `자정 직후 월요일 알람을 앞당기면 일요일 밤이다`() {
        assertEquals(
            ms("2026-12-27T23:45:00"),
            DateTimeUtils.nextAlarmTimeMs(alarm(0, 15, weekdays), 30, ms("2026-12-27T22:45:00"))
        )
    }

    @Test fun `첫날은 다가오는 두 날짜 중에서 고른다`() {
        val now = ms("2026-12-28T01:00:00")
        assertEquals(
            listOf("2027-01-02", "2027-01-09").map(LocalDate::parse),
            DateTimeUtils.firstDayChoices(alarm(7, 20, saturday, AlarmEntity.BIWEEKLY), now)
        )
        // 오늘 시각이 지났으면 내일과 모레다.
        assertEquals(
            listOf("2026-12-29", "2026-12-30").map(LocalDate::parse),
            DateTimeUtils.firstDayChoices(alarm(0, 30, mode = AlarmEntity.EVERY_OTHER_DAY), now)
        )
    }

    @Test fun `고른 첫날을 저장하면 그날부터 울린다`() {
        val now = ms("2026-12-30T12:00:00")   // 수요일
        for (mode in listOf(AlarmEntity.BIWEEKLY, AlarmEntity.EVERY_OTHER_DAY)) {
            val a = alarm(7, 0, weekdays, mode)
            DateTimeUtils.firstDayChoices(a, now).forEach { day ->
                assertEquals(listOf(day.toString()), ringDays(a.copy(repeatAnchor = day.toEpochDay()), "2026-12-30T12:00:00", 1))
            }
        }
    }
}

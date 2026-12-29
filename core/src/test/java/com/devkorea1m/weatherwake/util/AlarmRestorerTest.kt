package com.devkorea1m.weatherwake.util

import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.worker.CheckOutcome
import com.devkorea1m.weatherwake.worker.CheckRecord
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class AlarmRestorerTest {

    private val original = TimeZone.getDefault()
    @Before fun setUp() = TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"))
    @After fun tearDown() = TimeZone.setDefault(original)

    private fun ms(s: String) = LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun ring(rungAt: String, originalAt: String) = RingRecord(ms(rungAt), ms(originalAt))
    private val daily7 = AlarmEntity(id = 1, hour = 7, minute = 0)
    private val moved7 = daily7.copy(isMoved = true, movedReason = "RAIN")
    private fun advanced(originalAt: String, min: Int = 30) =
        CheckRecord(ms(originalAt), ms(originalAt) - 90 * 60_000L, CheckOutcome.ADVANCED, WeatherConditionType.RAIN, min)

    /** 다시 건 뒤 울리는 시각 */
    private fun ringsAt(alarm: AlarmEntity, ring: RingRecord?, check: CheckRecord?, now: String): Long {
        val plan = RestorePlan.of(alarm, ring, check, ms(now)) as RestorePlan.Schedule
        return DateTimeUtils.nextAlarmTimeMs(alarm, plan.advanceMin, plan.fromMs)
    }

    @Test fun `앞당겨 울린 뒤 다시 걸어도 원래 시각에 또 울리지 않는다`() {
        val rang = ring("2027-01-13T06:30:00", "2027-01-13T07:00:00")
        assertEquals(ms("2027-01-14T07:00:00"), ringsAt(daily7, rang, null, "2027-01-13T06:35:00"))
        assertEquals(ms("2027-01-14T07:00:00"), ringsAt(daily7, rang, null, "2027-01-13T07:10:00"))
    }

    @Test fun `자정을 넘겨 앞당겨 울려도 다음 울림은 하루 뒤다`() {
        val alarm = daily7.copy(hour = 0, minute = 10)
        val rang = ring("2027-01-12T23:40:00", "2027-01-13T00:10:00")
        assertEquals(ms("2027-01-14T00:10:00"), ringsAt(alarm, rang, null, "2027-01-12T23:40:01"))
    }

    @Test fun `자정 직전 알람은 울린 뒤에도 다음 날 울린다`() {
        val alarm = daily7.copy(hour = 23, minute = 58)
        val rang = ring("2027-01-12T23:58:00", "2027-01-12T23:58:00")
        assertEquals(ms("2027-01-13T23:58:00"), ringsAt(alarm, rang, null, "2027-01-13T00:03:00"))
    }

    @Test fun `시계를 울리기 전으로 되돌리면 다시 울린다`() {
        val rang = ring("2027-01-13T06:30:00", "2027-01-13T07:00:00")
        assertEquals(ms("2027-01-13T07:00:00"), ringsAt(daily7, rang, null, "2027-01-13T06:00:00"))
    }

    @Test fun `앞당겨 둔 알람은 다시 걸어도 앞당긴 시각이다`() {
        assertEquals(ms("2027-01-13T06:30:00"),
            ringsAt(moved7, null, advanced("2027-01-13T07:00:00"), "2027-01-13T06:29:55"))
    }

    @Test fun `앞당긴 시각이 꺼진 사이 지났으면 원래 시각에 울린다`() {
        assertEquals(ms("2027-01-13T07:00:00"),
            ringsAt(moved7, null, advanced("2027-01-13T07:00:00"), "2027-01-13T06:40:00"))
    }

    @Test fun `다른 날이나 다른 시간대의 앞당김은 쓰지 않는다`() {
        assertEquals(ms("2027-01-14T07:00:00"),
            ringsAt(moved7, null, advanced("2027-01-13T07:00:00"), "2027-01-13T08:00:00"))
        val check = advanced("2027-01-13T07:00:00")
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))        // 서울과 같은 시각
        assertEquals(ms("2027-01-13T06:30:00"), ringsAt(moved7, null, check, "2027-01-13T06:00:00"))
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))     // 한 시간 늦다
        assertEquals(ms("2027-01-13T07:00:00"), ringsAt(moved7, null, check, "2027-01-13T05:00:00"))
    }

    @Test fun `한 번짜리 알람은 울렸으면 다시 걸지 않고 안 울렸으면 건다`() {
        val once = daily7.copy(repeatDays = 0)
        val rang = ring("2027-01-13T07:00:00", "2027-01-13T07:00:00")
        assertEquals(RestorePlan.AlreadyRang, RestorePlan.of(once, rang, null, ms("2027-01-13T07:00:30")))
        assertEquals(ms("2027-01-13T07:00:00"), ringsAt(once, null, null, "2027-01-13T06:00:00"))
    }

    @Test fun `걸어 둔 알람은 저장했다 꺼내도 같다`() {
        val alarm = AlarmEntity(id = 7, hour = 0, minute = 10, repeatDays = 0b1000001, repeatMode = AlarmEntity.BIWEEKLY,
            repeatAnchor = 20_800, soundUri = "content://media/a?title=x|y")
        for (armed in listOf(ArmedAlarm(alarm, 1_000, 2_000, "SNOW"), ArmedAlarm(alarm, 3_000, 2_000, snooze = true))) {
            assertEquals(armed, ArmedAlarm.decode(armed.encode()))
        }
        assertNull(ArmedAlarm.decode(null))
        assertNull(ArmedAlarm.decode("1|2|3"))
    }

    @Test fun `재부팅하는 사이 지난 알람은 늦게라도 울린다`() {
        val now = ms("2027-01-13T07:01:30")
        fun at(s: String) = ArmedAlarm(daily7, ms(s), ms("2027-01-13T07:00:00"))
        val late = at("2027-01-13T07:00:00").afterBoot(now)!!
        assertTrue(late.isLateRing(now) && late.originalMs == ms("2027-01-13T07:00:00"))
        // 잠긴 채 켜질 때 건 것을, 잠금을 푼 직후에도 알아본다
        assertTrue(late.afterBoot(now + 2_000)!!.isLateRing(now + 2_000))
        assertNull(at("2027-01-13T06:30:00").afterBoot(now))
        assertFalse(at("2027-01-13T07:30:00").afterBoot(now)!!.isLateRing(now))
    }

    /** 2년 동안 매일 울리고 끄기를 되풀이한다. 서머타임, 연말, 윤년(2028)이 모두 들어간다. */
    @Test fun `어느 시간대에서든 하루도 빠지거나 두 번 울리지 않는다`() {
        for (zone in listOf("Asia/Seoul", "America/New_York", "Europe/London", "Australia/Lord_Howe", "America/St_Johns")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            for ((hour, minute) in listOf(0 to 10, 1 to 30, 2 to 30, 7 to 0, 23 to 58)) for (advance in listOf(0, 15, 60)) {
                val alarm = daily7.copy(hour = hour, minute = minute)
                var day = java.time.LocalDate.parse("2027-01-13")
                var from = ms("2027-01-12T22:00:00").let { if (hour == 23) it + 2 * 3_600_000 else it }
                repeat(730) {
                    val ringMs = DateTimeUtils.nextAlarmTimeMs(alarm, advance, from)
                    val originalMs = ringMs + advance * 60_000L
                    assertEquals("$zone $hour:$minute -$advance", ms("${day}T%02d:%02d:00".format(hour, minute)), originalMs)
                    from = RingRecord(ringMs, originalMs).searchFromMs(ringMs + 1_000)
                    day = day.plusDays(1)
                }
            }
        }
    }
}

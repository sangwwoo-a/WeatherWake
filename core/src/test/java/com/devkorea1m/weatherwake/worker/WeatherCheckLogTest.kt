package com.devkorea1m.weatherwake.worker

import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCheckLogTest {

    @Test
    fun `확인 기록 키에서 알람 ID 를 꺼낸다`() {
        assertEquals(7, WeatherCheckLog.alarmIdOf("record_7"))
        assertEquals(120, WeatherCheckLog.alarmIdOf("record_120"))
    }

    @Test
    fun `확인 기록이 아닌 키는 무시한다`() {
        assertNull(WeatherCheckLog.alarmIdOf("missed_last_check"))
        assertNull(WeatherCheckLog.alarmIdOf("record_"))
        assertNull(WeatherCheckLog.alarmIdOf("record_x"))
        assertNull(WeatherCheckLog.alarmIdOf(null))   // API 30+ 에서 전체 삭제 때 null 이 온다
    }

    private val min = 60_000L
    private val alarm = 10_000 * min

    private fun record(outcome: CheckOutcome, advanceMin: Int = 0) =
        CheckRecord(alarm, alarm - 90 * min, outcome, WeatherConditionType.RAIN, advanceMin)

    @Test
    fun `결과는 확인한 뒤부터 알람이 울리기 전까지만 유효하다`() {
        val r = record(CheckOutcome.CLEAR)
        assertFalse(r.isBeforeRing(alarm - 91 * min))   // 시계를 되돌린 경우
        assertTrue(r.isBeforeRing(alarm - 90 * min))
        assertTrue(r.isBeforeRing(alarm - 1))
        assertFalse(r.isBeforeRing(alarm))
    }

    @Test
    fun `앞당긴 알람은 원래 시각이 아니라 앞당겨 울린 때부터 지난 결과다`() {
        val r = record(CheckOutcome.ADVANCED, advanceMin = 30)
        assertTrue(r.isBeforeRing(alarm - 30 * min - 1))
        assertFalse(r.isBeforeRing(alarm - 30 * min))
    }

    @Test
    fun `앞당긴 기록에서 울린 시각과 원래 시각을 꺼낸다`() {
        assertEquals(
            MovedTime(ringMs = alarm - 30 * min, originalMs = alarm, advanceMin = 30),
            record(CheckOutcome.ADVANCED, advanceMin = 30).movedTime()
        )
    }

    @Test
    fun `앞당기지 않은 기록에는 앞당김 시각이 없다`() {
        CheckOutcome.entries.filter { it != CheckOutcome.ADVANCED }.forEach {
            assertNull(it.name, record(it, advanceMin = 30).movedTime())
        }
        assertNull(record(CheckOutcome.ADVANCED, advanceMin = 0).movedTime())
    }
}

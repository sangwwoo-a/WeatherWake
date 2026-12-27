package com.devkorea1m.weatherwake

import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.worker.CheckOutcome
import com.devkorea1m.weatherwake.worker.CheckRecord
import com.devkorea1m.weatherwake.worker.MovedTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingDisplayTest {

    private val min = 60_000L
    private val alarm = 10_000 * min

    private fun record(outcome: CheckOutcome, advanceMin: Int = 0) =
        CheckRecord(alarm, alarm - 90 * min, outcome, WeatherConditionType.RAIN, advanceMin)

    private val advanced = record(CheckOutcome.ADVANCED, advanceMin = 30)
    private val clear = record(CheckOutcome.CLEAR)

    @Test fun `비로 앞당기면 우산과 앞당김 선을 보여 준다`() {
        val d = RingDisplay.of(true, "RAIN", advanced, alarm - 30 * min)
        assertEquals(RingPicture.UMBRELLA, d.picture)
        assertEquals(MovedTime(alarm - 30 * min, alarm, 30), d.moved)
        assertFalse(d.onTimeClear)
    }

    @Test fun `눈으로 앞당기면 눈송이를 보여 준다`() =
        assertEquals(RingPicture.SNOWFLAKE, RingDisplay.of(true, "SNOW", advanced, alarm - 30 * min).picture)

    @Test fun `앞당긴 기록이 없거나 울린 때와 맞지 않으면 선만 숨긴다`() {
        assertNull(RingDisplay.of(true, "RAIN", null, alarm - 30 * min).moved)
        assertNull(RingDisplay.of(true, "RAIN", clear, alarm - 30 * min).moved)
        val other = RingDisplay.of(true, "RAIN", advanced, alarm - 45 * min)
        assertNull(other.moved)
        assertEquals(RingPicture.UMBRELLA, other.picture)
    }

    @Test fun `비 눈 예보가 없다고 확인한 제시간 알람에만 해를 보여 준다`() {
        val d = RingDisplay.of(false, "", clear, alarm + 200)
        assertEquals(RingPicture.SUN, d.picture)
        assertTrue(d.onTimeClear)
        assertNull(d.moved)
    }

    @Test fun `확인하지 못했거나 비 예보였으면 해 대신 알람 시계를 보여 준다`() {
        assertEquals(RingPicture.ALARM_CLOCK, RingDisplay.of(false, "", null, alarm).picture)
        CheckOutcome.entries.filter { it != CheckOutcome.CLEAR }.forEach {
            assertEquals(it.name, RingPicture.ALARM_CLOCK, RingDisplay.of(false, "", record(it), alarm).picture)
        }
    }

    @Test fun `5분 더 뒤에 다시 울리면 해도 앞당김 선도 없다`() {
        val afterClear = RingDisplay.of(false, "", clear, alarm + 5 * min)
        assertEquals(RingPicture.ALARM_CLOCK, afterClear.picture)
        assertFalse(afterClear.onTimeClear)

        val afterRain = RingDisplay.of(false, "", advanced, alarm - 25 * min)
        assertEquals(RingPicture.ALARM_CLOCK, afterRain.picture)
        assertNull(afterRain.moved)
    }
}

package com.devkorea1m.weatherwake.worker

import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.data.model.WeatherConditionType.CLEAR
import com.devkorea1m.weatherwake.data.model.WeatherConditionType.RAIN
import com.devkorea1m.weatherwake.data.model.WeatherConditionType.SNOW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCheckRulesTest {

    private val alarm = AlarmEntity(id = 1, hour = 7, minute = 0, rainAdvanceMin = 30, snowAdvanceMin = 60)   // 민감도 보통
    private val min = 60_000L

    private fun decide(
        type: com.devkorea1m.weatherwake.data.model.WeatherConditionType,
        rain: Float? = null,
        snow: Float? = null,
        a: AlarmEntity = alarm,
        diffMin: Long = 90
    ) = WeatherCheckRules.decide(type, rain, snow, a, diffMin)

    // ── 1.2.9 와 같아야 하는 앞당김 조건 ──────────────────────

    @Test fun `기준을 넘는 비와 눈은 앞당긴다`() {
        assertEquals(CheckOutcome.ADVANCED, decide(RAIN, rain = 1.0f))
        assertEquals(CheckOutcome.ADVANCED, decide(SNOW, snow = 3.0f))
    }

    @Test fun `기준에 못 미치는 비와 눈은 앞당기지 않는다`() {
        assertEquals(CheckOutcome.BELOW_THRESHOLD, decide(RAIN, rain = 0.9f))
        assertEquals(CheckOutcome.BELOW_THRESHOLD, decide(SNOW, snow = 2.9f))
    }

    @Test fun `강수량이 없거나 0 이면 보통 민감도까지는 앞당기고 둔감은 앞당기지 않는다`() {
        val low = alarm.copy(rainSensitivity = 3, snowSensitivity = 3)
        for (amount in listOf(null, 0f)) {
            assertEquals(CheckOutcome.ADVANCED, decide(RAIN, rain = amount))
            assertEquals(CheckOutcome.ADVANCED, decide(SNOW, snow = amount))
            assertEquals(CheckOutcome.BELOW_THRESHOLD, decide(RAIN, rain = amount, a = low))
            assertEquals(CheckOutcome.BELOW_THRESHOLD, decide(SNOW, snow = amount, a = low))
        }
    }

    @Test fun `남은 시간이 앞당길 분보다 길 때만 앞당긴다`() {
        assertEquals(CheckOutcome.ADVANCED, decide(RAIN, rain = 5f, diffMin = 31))
        assertEquals(CheckOutcome.TOO_LATE, decide(RAIN, rain = 5f, diffMin = 30))
        assertEquals(CheckOutcome.TOO_LATE, decide(SNOW, snow = 5f, diffMin = 45))
    }

    @Test fun `이미 앞당긴 알람은 다시 건드리지 않고 맑아지면 되돌릴 수 있게 CLEAR 를 준다`() {
        val moved = alarm.copy(isMoved = true, movedReason = "RAIN")
        assertEquals(CheckOutcome.ALREADY_MOVED, decide(RAIN, rain = 5f, a = moved))
        assertEquals(CheckOutcome.CLEAR, decide(CLEAR, a = moved))
    }

    // ── 새 동작 ──────────────────────────────────────────────

    @Test fun `앞당김 없음이면 비가 와도 앞당김으로 표시하지 않는다`() {
        assertEquals(CheckOutcome.ADVANCE_OFF, decide(RAIN, rain = 5f, a = alarm.copy(rainAdvanceMin = 0)))
    }

    @Test fun `실패하면 10분 뒤 다시 확인하고 앞당길 시간이 없으면 그만둔다`() {
        val alarmMs = 1_000 * min
        assertEquals(alarmMs - 80 * min, WeatherCheckRules.nextRetryMs(alarmMs - 90 * min, alarmMs, alarm))
        // 비 30분 + 여유 2분 = 32분 전까지가 마지막 시도
        assertEquals(alarmMs - 32 * min, WeatherCheckRules.nextRetryMs(alarmMs - 42 * min, alarmMs, alarm))
        assertNull(WeatherCheckRules.nextRetryMs(alarmMs - 41 * min, alarmMs, alarm))
    }

    @Test fun `앞당김이 모두 없음이어도 재시도 시각을 계산한다`() {
        val off = alarm.copy(rainAdvanceMin = 0, snowAdvanceMin = 0)
        assertEquals(920 * min, WeatherCheckRules.nextRetryMs(910 * min, 1_000 * min, off))
    }

    @Test fun `붙어 있는 알람은 함께 확인하고 이미 확인했거나 먼 알람은 뺀다`() {
        val now = 1_000 * min
        assertTrue(WeatherCheckRules.isDue(now, now + 90 * min, alreadyChecked = false))
        assertTrue(WeatherCheckRules.isDue(now, now + 99 * min, alreadyChecked = false))
        assertFalse(WeatherCheckRules.isDue(now, now + 100 * min, alreadyChecked = false))
        assertFalse(WeatherCheckRules.isDue(now, now + 90 * min, alreadyChecked = true))
        assertFalse(WeatherCheckRules.isDue(now, now, alreadyChecked = false))
    }

    @Test fun `확인 기록은 그날 울리는 알람에만 붙는다`() {
        val ring = 10_000 * min
        assertTrue(WeatherCheckRules.belongsToRing(ring, ring))                    // 제시간
        assertTrue(WeatherCheckRules.belongsToRing(ring + 60 * min, ring))         // 60분 앞당겨 울림
        assertTrue(WeatherCheckRules.belongsToRing(ring - 15 * min, ring))         // 5분 더 세 번
        assertFalse(WeatherCheckRules.belongsToRing(ring - 24 * 60 * min, ring))   // 어제 기록
    }

    // ── 기록 저장 형식 ────────────────────────────────────────

    @Test fun `기록은 저장했다 읽어도 같고 깨진 값은 null 이다`() {
        val record = CheckRecord(123L, 45L, CheckOutcome.ADVANCED, SNOW, 60)
        assertEquals(record, CheckRecord.decode(record.encode()))
        for (bad in listOf(null, "", "1|2|3", "x|2|CLEAR|CLEAR|0", "1|2|NOPE|CLEAR|0", "1|2|CLEAR|NOPE|0")) {
            assertNull(CheckRecord.decode(bad))
        }
    }
}

package com.devkorea1m.weatherwake.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}

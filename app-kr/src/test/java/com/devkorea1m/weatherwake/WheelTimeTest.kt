package com.devkorea1m.weatherwake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelTimeTest {

    @Test fun 첫_칸은_12시다() {
        assertEquals(0, WheelTime.hour24(0, pm = false))    // 오전 12시
        assertEquals(12, WheelTime.hour24(0, pm = true))    // 오후 12시
        assertEquals(7, WheelTime.hour24(7, pm = false))
        assertEquals(23, WheelTime.hour24(11, pm = true))
    }

    @Test fun 열한시와_열두시_사이에서만_오전_오후가_바뀐다() {
        assertTrue(WheelTime.crossesNoon(11, 0))
        assertTrue(WheelTime.crossesNoon(0, 11))
        assertFalse(WheelTime.crossesNoon(0, 1))
        assertFalse(WheelTime.crossesNoon(5, 6))
    }

    @Test fun 분이_한_바퀴_돌면_시가_따라간다() {
        assertEquals(1, WheelTime.hourCarry(59, 0))
        assertEquals(-1, WheelTime.hourCarry(0, 59))
        assertEquals(0, WheelTime.hourCarry(29, 30))
    }
}

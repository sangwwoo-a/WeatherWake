package com.devkorea1m.weatherwake.review

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewRulesTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000 * day

    private fun due(boosted: Int = 0, wakeDays: Int = 0, useDays: Int = 10, last: Long = 0L) =
        ReviewRules.isDue(boosted, wakeDays, useDays, last, now)

    @Test fun `앞당겨진 알람 한 번이면 묻는다`() = assertTrue(due(boosted = 1))

    @Test fun `앞당겨진 적이 없어도 5일을 알람으로 일어났으면 묻는다`() {
        assertFalse(due(wakeDays = 4))
        assertTrue(due(wakeDays = 5))
    }

    @Test fun `설치 첫날에는 묻지 않는다`() = assertFalse(due(boosted = 3, wakeDays = 9, useDays = 1))

    @Test fun `한 번 물은 뒤 90일 동안은 다시 묻지 않는다`() {
        assertFalse(due(boosted = 5, wakeDays = 30, last = now - 89 * day))
        assertTrue(due(boosted = 5, wakeDays = 30, last = now - 90 * day))
    }
}

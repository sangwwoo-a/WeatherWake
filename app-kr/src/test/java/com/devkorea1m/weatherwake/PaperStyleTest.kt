package com.devkorea1m.weatherwake

import org.junit.Assert.assertEquals
import org.junit.Test

class PaperStyleTest {
    @Test fun `저장한 이름을 그대로 되찾는다`() =
        PaperStyle.entries.forEach { assertEquals(it, PaperStyle.fromName(it.name)) }

    @Test fun `고른 적이 없거나 모르는 값이면 기본 색상이다`() {
        assertEquals(PaperStyle.COLOR, PaperStyle.fromName(null))
        assertEquals(PaperStyle.COLOR, PaperStyle.fromName("CRAYON"))
    }
}

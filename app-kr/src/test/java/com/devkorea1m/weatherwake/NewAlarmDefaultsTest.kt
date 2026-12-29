package com.devkorea1m.weatherwake

import com.devkorea1m.weatherwake.data.model.AlarmEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 새 알람은 비 오는 날 15분, 눈 오는 날 30분 일찍 울리는 것에서 시작한다. */
class NewAlarmDefaultsTest {

    @Test fun `새 알람의 처음 값은 비 15분 눈 30분이다`() {
        val alarm = AlarmEntity(hour = 7, minute = 0)
        assertEquals(15 to 30, alarm.rainAdvanceMin to alarm.snowAdvanceMin)
    }

    /** 1.2.11 에서는 편집 화면이 옛 숫자(30, 60)를 따로 들고 있어 위의 처음 값이 쓰이지 않았다. */
    @Test fun `화면 코드에 앞당길 분을 숫자로 따로 적지 않는다`() {
        val number = Regex("""(?i)(rain|snow)_?advance\w*"?\s*(=|,)\s*\d+""")
        val found = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().filter { number.containsMatchIn(it) }.map { "${file.name}: ${it.trim()}" }
        }.toList()
        assertTrue("$found", found.isEmpty())
    }
}

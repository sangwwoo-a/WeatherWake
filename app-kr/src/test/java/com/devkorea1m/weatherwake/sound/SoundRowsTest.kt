package com.devkorea1m.weatherwake.sound

import com.devkorea1m.weatherwake.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundRowsTest {

    private val default = AlarmSound("", "기본 알람음")
    private val argon = AlarmSound("content://media/internal/audio/media/1?title=Argon", "Argon")
    private val carbon = AlarmSound("content://media/internal/audio/media/2?title=Carbon", "Carbon")
    private val ring = AlarmSound("content://media/internal/audio/media/3?title=Ring", "Ring")
    private val phone = PhoneSounds(listOf(argon, carbon), listOf(ring))

    private fun rows(selected: AlarmSound, saved: AlarmSound = selected, phone: PhoneSounds? = this.phone, playing: Boolean = false) =
        soundRows(default, saved, phone, selected.uri, playing)

    private fun List<SoundRow>.items() = filterIsInstance<SoundRow.Item>()
    private fun List<SoundRow>.headers() = filterIsInstance<SoundRow.Header>().map { it.title }

    @Test fun 기본_알람음_다음에_알람음과_벨소리가_온다() {
        val rows = rows(default)
        assertEquals(listOf(default, argon, carbon, ring), rows.items().map { it.sound })
        assertEquals(listOf(R.string.sound_section_alarm, R.string.sound_section_ringtone), rows.headers())
    }

    @Test fun 고름_표시는_항상_하나다() {
        for (sound in listOf(default, argon, ring)) {
            assertEquals(listOf(sound), rows(sound).items().filter { it.isSelected }.map { it.sound })
        }
        val twice = PhoneSounds(listOf(argon, argon), emptyList())
        assertEquals(1, rows(argon, phone = twice).items().count { it.isSelected })
    }

    @Test fun 듣는_중_표시는_고른_소리에만_붙는다() {
        assertEquals(listOf(carbon), rows(carbon, playing = true).items().filter { it.isPlaying }.map { it.sound })
        assertTrue(rows(carbon).items().none { it.isPlaying })
    }

    @Test fun 목록에_없는_소리를_쓰던_알람은_지금_쓰는_소리로_보인다() {
        val old = AlarmSound("content://media/internal/audio/media/99", "Ding")
        val rows = rows(old)
        assertEquals(R.string.sound_section_current, rows.headers().first())
        assertEquals(listOf(old), rows.items().filter { it.isSelected }.map { it.sound })
        // 다른 소리를 골라도 되돌아갈 수 있게 남아 있다
        assertTrue(rows(argon, saved = old).items().any { it.sound == old && !it.isSelected })
    }

    @Test fun 주소_뒤의_제목이_달라도_같은_소리다() {
        val saved = AlarmSound("content://media/internal/audio/media/2", "Carbon")
        val rows = rows(saved)
        assertFalse(R.string.sound_section_current in rows.headers())
        assertEquals(listOf(carbon), rows.items().filter { it.isSelected }.map { it.sound })
        assertFalse(argon.isSameAs(carbon.uri))
        assertFalse(argon.isSameAs(""))
    }

    @Test fun 카드의_첫_줄과_마지막_줄을_표시한다() {
        val items = rows(default).items()
        assertEquals(listOf(true, true, false, true), items.map { it.isFirst })
        assertEquals(listOf(true, false, true, true), items.map { it.isLast })
    }

    @Test fun 읽는_중이거나_소리가_없으면_기본_알람음만_보인다() {
        assertEquals(1, rows(default, phone = null).size)
        assertEquals(1, rows(default, phone = PhoneSounds(emptyList(), emptyList())).size)
    }
}

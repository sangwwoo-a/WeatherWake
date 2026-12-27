package com.devkorea1m.weatherwake.sound

import androidx.annotation.StringRes
import com.devkorea1m.weatherwake.R

/** 알람음 목록의 한 줄 */
sealed interface SoundRow {

    data class Header(@StringRes val title: Int) : SoundRow

    /** @param isFirst 카드의 첫 줄, [isLast] 카드의 마지막 줄 */
    data class Item(
        val sound: AlarmSound,
        val isSelected: Boolean,
        val isPlaying: Boolean,
        val isFirst: Boolean,
        val isLast: Boolean,
    ) : SoundRow
}

/**
 * 목록에 보일 줄을 만든다. 기본 알람음 → (목록에 없는 소리를 쓰던 알람이면) 지금 쓰는 소리 → 알람음 → 벨소리.
 *
 * @param default     "기본 알람음"
 * @param saved       이 화면을 열 때 알람에 저장되어 있던 소리
 * @param phone       휴대폰의 소리. 아직 읽는 중이면 null
 * @param selectedUri 고른 소리
 */
fun soundRows(
    default: AlarmSound,
    saved: AlarmSound,
    phone: PhoneSounds?,
    selectedUri: String,
    isPlaying: Boolean,
): List<SoundRow> {
    // 같은 소리가 두 번 나와도 고름 표시는 하나만 한다.
    var selectionShown = false
    fun card(sounds: List<AlarmSound>) = sounds.mapIndexed { i, sound ->
        val selected = !selectionShown && sound.isSameAs(selectedUri)
        if (selected) selectionShown = true
        SoundRow.Item(sound, selected, selected && isPlaying, isFirst = i == 0, isLast = i == sounds.lastIndex)
    }
    fun section(@StringRes title: Int, sounds: List<AlarmSound>) =
        if (sounds.isEmpty()) emptyList() else listOf(SoundRow.Header(title)) + card(sounds)

    val rows = card(listOf(default)).toMutableList<SoundRow>()
    if (phone == null) return rows
    if (saved.uri.isNotEmpty() && phone.find(saved.uri) == null) rows += section(R.string.sound_section_current, listOf(saved))
    rows += section(R.string.sound_section_alarm, phone.alarms)
    rows += section(R.string.sound_section_ringtone, phone.ringtones)
    return rows
}

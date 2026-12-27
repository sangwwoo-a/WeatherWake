package com.devkorea1m.weatherwake.sound

import android.content.Context
import android.media.RingtoneManager
import com.devkorea1m.weatherwake.R

/** 휴대폰에 들어 있는 알람음과 벨소리를 읽는다. 오래 걸릴 수 있어 화면을 그리는 스레드에서 부르지 않는다. */
object SoundLibrary {

    fun load(context: Context): PhoneSounds {
        val alarms = query(context, RingtoneManager.TYPE_ALARM)
        val ringtones = query(context, RingtoneManager.TYPE_RINGTONE).filter { ring -> alarms.none { it.isSameAs(ring.uri) } }
        return PhoneSounds(alarms, ringtones)
    }

    private fun query(context: Context, type: Int): List<AlarmSound> = runCatching {
        val manager = RingtoneManager(context).apply { setType(type) }
        val cursor = manager.cursor ?: return emptyList()
        buildList {
            while (cursor.moveToNext()) {
                val uri = manager.getRingtoneUri(cursor.position) ?: continue
                val name = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)
                    ?: context.getString(R.string.sound_fallback_name_format, cursor.position + 1)
                add(AlarmSound(uri.toString(), name))
            }
        }
    }.getOrDefault(emptyList())
}

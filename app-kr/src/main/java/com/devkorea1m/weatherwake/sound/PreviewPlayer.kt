package com.devkorea1m.weatherwake.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri

/** 고른 소리를 한 번 들려준다. 새로 틀면 앞의 소리는 멈춘다. */
class PreviewPlayer(private val context: Context) {

    private var player: MediaPlayer? = null

    val isPlaying: Boolean get() = player != null

    /**
     * @param onEnd 끝까지 들려주고 스스로 멈췄을 때. [stop] 으로 멈출 때는 부르지 않는다.
     * @return 소리를 틀었으면 true, 틀 수 없는 소리면 false
     */
    fun play(sound: AlarmSound, onEnd: () -> Unit): Boolean {
        stop()
        val uri = (if (sound.uri.isEmpty()) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) else Uri.parse(sound.uri))
            ?: return false
        val new = MediaPlayer()
        return try {
            new.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            new.setDataSource(context, uri)
            new.setOnCompletionListener {
                stop()
                onEnd()
            }
            new.prepare()
            new.start()
            player = new
            true
        } catch (e: Exception) {
            new.release()
            false
        }
    }

    fun stop() {
        player?.release()
        player = null
    }
}

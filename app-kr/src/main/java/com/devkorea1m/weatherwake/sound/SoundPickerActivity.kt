package com.devkorea1m.weatherwake.sound

import com.devkorea1m.weatherwake.PaperActivity
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.view.isVisible
import com.devkorea1m.weatherwake.R
import com.devkorea1m.weatherwake.drawTitleWithPencil
import com.devkorea1m.weatherwake.databinding.ActivitySoundPickerBinding
import com.devkorea1m.weatherwake.enablePaperEdgeToEdge
import com.devkorea1m.weatherwake.padForSystemBars

/**
 * 마지막 단계: 알람음 고르기.
 *
 * 소리를 누르면 고르면서 바로 들려주고, 고른 소리를 다시 누르거나 위쪽 버튼을 누르면 멈춘다.
 * 화면을 떠나면 멈추고, 화면을 열 때 저절로 들려주지는 않는다.
 *
 * 반환: [EXTRA_SOUND_URI] (빈 글자면 기본 알람음), [EXTRA_SOUND_NAME]
 */
class SoundPickerActivity : PaperActivity() {

    companion object {
        const val EXTRA_SOUND_URI  = "sound_uri"
        const val EXTRA_SOUND_NAME = "sound_name"
        private const val MIN_HEIGHT_FOR_WAVE_DP = 480
    }

    private lateinit var b: ActivitySoundPickerBinding
    private val vm: SoundPickerViewModel by viewModels()
    private val player by lazy { PreviewPlayer(this) }
    private val adapter = SoundListAdapter(::onSoundTapped)

    private lateinit var default: AlarmSound
    private lateinit var saved: AlarmSound

    override fun onCreate(savedInstanceState: Bundle?) {
        enablePaperEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivitySoundPickerBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.padForSystemBars()
        b.toolbar.drawTitleWithPencil()
        b.toolbar.setNavigationOnClickListener { finish() }
        volumeControlStream = AudioManager.STREAM_ALARM   // 이 화면의 음량 키는 알람 음량을 바꾼다

        default = AlarmSound("", getString(R.string.label_default_alarm_sound))
        val savedUri = intent.getStringExtra(EXTRA_SOUND_URI).orEmpty()
        saved = if (savedUri.isEmpty()) default else AlarmSound(savedUri, intent.getStringExtra(EXTRA_SOUND_NAME).orEmpty())
        vm.startWith(saved)

        b.ivWave.isVisible = resources.configuration.screenHeightDp >= MIN_HEIGHT_FOR_WAVE_DP
        b.recyclerSounds.adapter = adapter
        b.recyclerSounds.itemAnimator = null   // 고를 때마다 줄이 깜빡이지 않게
        b.btnPlay.setOnClickListener { onSoundTapped(selectedSound()) }
        vm.phoneSounds.observe(this) { render() }
        render()

        b.btnConfirm.setOnClickListener {
            val sound = selectedSound()
            setResult(RESULT_OK, Intent().putExtra(EXTRA_SOUND_URI, sound.uri).putExtra(EXTRA_SOUND_NAME, sound.name))
            finish()
        }
    }

    private fun selectedSound() = if (vm.selectedUri.isEmpty()) default else AlarmSound(vm.selectedUri, vm.selectedName)

    private fun onSoundTapped(sound: AlarmSound) {
        val stopping = player.isPlaying && sound.isSameAs(vm.selectedUri)
        vm.select(sound)
        if (stopping) {
            player.stop()
        } else if (!player.play(sound, onEnd = ::render)) {
            Toast.makeText(this, R.string.message_sound_preview_failed, Toast.LENGTH_SHORT).show()
        }
        render()
    }

    private fun render() {
        val playing = player.isPlaying
        b.tvPickedState.setText(if (playing) R.string.sound_picked_playing else R.string.sound_picked)
        b.tvPickedName.text = selectedSound().name
        b.btnPlay.setImageResource(if (playing) R.drawable.ic_stop else R.drawable.ic_play)
        b.btnPlay.contentDescription = getString(if (playing) R.string.desc_stop_sound else R.string.desc_play_sound)
        b.ivWave.alpha = if (playing) 1f else 0.4f
        adapter.submitList(soundRows(default, saved, vm.phoneSounds.value, vm.selectedUri, playing))
    }

    override fun onPause() {
        super.onPause()
        player.stop()
        render()
    }
}

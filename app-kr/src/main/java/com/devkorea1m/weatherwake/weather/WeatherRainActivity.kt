package com.devkorea1m.weatherwake.weather

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import com.devkorea1m.weatherwake.R
import com.devkorea1m.weatherwake.sound.SoundPickerActivity
import com.devkorea1m.weatherwake.util.AlarmConstants

/**
 * 2단계: 비 앞당김 시간 + 민감도 선택
 *
 * 진입: AlarmSettingActivity (날씨 연동 ON)
 * 진출: WeatherSnowActivity → SoundPickerActivity 체인
 * 반환: SoundPickerActivity.EXTRA_SOUND_URI/NAME + EXTRA_RAIN/SNOW_ADVANCE/SENSITIVITY
 */
class WeatherRainActivity : WeatherSettingActivity() {

    companion object {
        const val EXTRA_RAIN_ADVANCE     = "rain_advance_min"
        const val EXTRA_SNOW_ADVANCE     = "snow_advance_min"
        const val EXTRA_RAIN_SENSITIVITY = "rain_sensitivity"
        const val EXTRA_SNOW_SENSITIVITY = "snow_sensitivity"
    }

    override val subtitle = R.string.toolbar_subtitle_rain
    override val question = R.string.label_rain_threshold_question
    override val nextText = R.string.action_snow_setup
    override val levels = listOf(
        Level(R.drawable.level_rain_very,      R.string.label_threshold_0_1mm, R.string.rain_desc_very),
        Level(R.drawable.level_rain_sensitive, R.string.label_threshold_0_5mm, R.string.rain_desc_sensitive),
        Level(R.drawable.level_rain_normal,    R.string.label_threshold_1_0mm, R.string.rain_desc_normal),
        Level(R.drawable.level_rain_low,       R.string.label_threshold_3_0mm, R.string.rain_desc_low),
    )
    override val advanceExtra = EXTRA_RAIN_ADVANCE
    override val sensitivityExtra = EXTRA_RAIN_SENSITIVITY
    override val defaultAdvanceMin = AlarmConstants.DEFAULT_RAIN_ADVANCE_MIN

    private val snowLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                // 체인 끝 결과를 그대로 위로 전달
                setResult(RESULT_OK, result.data)
                finish()
            }
        }

    override fun goNext() = snowLauncher.launch(
        Intent(this, WeatherSnowActivity::class.java)
            .passInts(EXTRA_SNOW_ADVANCE to AlarmConstants.DEFAULT_SNOW_ADVANCE_MIN, EXTRA_SNOW_SENSITIVITY to 2)
            .putExtra(EXTRA_RAIN_ADVANCE, selectedAdvanceMin)
            .putExtra(EXTRA_RAIN_SENSITIVITY, selectedSensitivity)
            // 소리 정보도 체인으로 전달
            .putExtra(SoundPickerActivity.EXTRA_SOUND_URI, intent.getStringExtra(SoundPickerActivity.EXTRA_SOUND_URI))
            .putExtra(SoundPickerActivity.EXTRA_SOUND_NAME, intent.getStringExtra(SoundPickerActivity.EXTRA_SOUND_NAME))
    )
}

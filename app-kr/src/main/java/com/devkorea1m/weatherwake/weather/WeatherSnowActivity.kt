package com.devkorea1m.weatherwake.weather

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import com.devkorea1m.weatherwake.R
import com.devkorea1m.weatherwake.sound.SoundPickerActivity
import com.devkorea1m.weatherwake.util.AlarmConstants

/**
 * 3단계: 눈 앞당김 시간 + 민감도 선택
 *
 * 진입: WeatherRainActivity
 * 진출: SoundPickerActivity
 * 반환: SoundPickerActivity 결과 + 모든 날씨 설정값을 위로 전달
 */
class WeatherSnowActivity : WeatherSettingActivity() {

    override val subtitle = R.string.toolbar_subtitle_snow
    override val question = R.string.label_snow_threshold_question
    override val nextText = R.string.action_sound_setup
    override val levels = listOf(
        Level(R.drawable.level_snow_very,      R.string.label_threshold_snow_0_5cm, R.string.snow_desc_very),
        Level(R.drawable.level_snow_sensitive, R.string.label_threshold_snow_1cm,   R.string.snow_desc_sensitive),
        Level(R.drawable.level_snow_normal,    R.string.label_threshold_snow_1_3cm, R.string.snow_desc_normal),
        Level(R.drawable.level_snow_low,       R.string.label_threshold_snow_3cm,   R.string.snow_desc_low),
    )
    override val advanceExtra = WeatherRainActivity.EXTRA_SNOW_ADVANCE
    override val sensitivityExtra = WeatherRainActivity.EXTRA_SNOW_SENSITIVITY
    override val defaultAdvanceMin = AlarmConstants.DEFAULT_SNOW_ADVANCE_MIN

    private val soundPickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                setResult(RESULT_OK, Intent().putExtras(result.data ?: Intent())
                    .passInts(
                        WeatherRainActivity.EXTRA_RAIN_ADVANCE to AlarmConstants.DEFAULT_RAIN_ADVANCE_MIN,
                        WeatherRainActivity.EXTRA_RAIN_SENSITIVITY to 2,
                    )
                    .putExtra(WeatherRainActivity.EXTRA_SNOW_ADVANCE, selectedAdvanceMin)
                    .putExtra(WeatherRainActivity.EXTRA_SNOW_SENSITIVITY, selectedSensitivity))
                finish()
            }
        }

    override fun goNext() = soundPickerLauncher.launch(
        Intent(this, SoundPickerActivity::class.java)
            .putExtra(SoundPickerActivity.EXTRA_SOUND_URI, intent.getStringExtra(SoundPickerActivity.EXTRA_SOUND_URI))
            .putExtra(SoundPickerActivity.EXTRA_SOUND_NAME, intent.getStringExtra(SoundPickerActivity.EXTRA_SOUND_NAME))
    )
}

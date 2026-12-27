package com.devkorea1m.weatherwake

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.databinding.ActivityAlarmSettingBinding
import com.devkorea1m.weatherwake.databinding.DialogWeatherNoticeBinding
import com.devkorea1m.weatherwake.domain.Region
import com.devkorea1m.weatherwake.sound.SoundPickerActivity
import com.devkorea1m.weatherwake.util.currentRegion
import com.devkorea1m.weatherwake.viewmodel.AlarmViewModel
import com.devkorea1m.weatherwake.weather.WeatherRainActivity

class AlarmSettingActivity : PaperActivity() {

    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"

        /** 결과 Intent: 저장한 알람이 날씨 연동인지 (Boolean) */
        const val EXTRA_SAVED_WEATHER_LINKED = "saved_weather_linked"
    }

    private lateinit var b: ActivityAlarmSettingBinding
    private val viewModel: AlarmViewModel by viewModels()
    private var editAlarmId: Int = -1

    // 날씨 설정 화면에서 돌아올 때 결과 수신 (소리 선택까지 완료 후 저장)
    private val weatherRainLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val soundUri        = result.data?.getStringExtra(SoundPickerActivity.EXTRA_SOUND_URI)       ?: ""
                val soundName       = result.data?.getStringExtra(SoundPickerActivity.EXTRA_SOUND_NAME)      ?: getString(R.string.label_default_alarm_label)
                val rainAdvance     = result.data?.getIntExtra(WeatherRainActivity.EXTRA_RAIN_ADVANCE,     30) ?: 30
                val snowAdvance     = result.data?.getIntExtra(WeatherRainActivity.EXTRA_SNOW_ADVANCE,     60) ?: 60
                val rainSensitivity = result.data?.getIntExtra(WeatherRainActivity.EXTRA_RAIN_SENSITIVITY, 2)  ?: 2
                val snowSensitivity = result.data?.getIntExtra(WeatherRainActivity.EXTRA_SNOW_SENSITIVITY, 2)  ?: 2
                saveAlarm(soundUri, soundName, rainAdvance, snowAdvance, rainSensitivity, snowSensitivity)
            }
        }

    // 날씨 연동 OFF일 때: SoundPicker로 바로 이동
    private val soundPickerDirectLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val soundUri  = result.data?.getStringExtra(SoundPickerActivity.EXTRA_SOUND_URI)  ?: ""
                val soundName = result.data?.getStringExtra(SoundPickerActivity.EXTRA_SOUND_NAME) ?: getString(R.string.label_default_alarm_label)
                saveAlarm(soundUri, soundName,
                    pendingRainAdvance, pendingSnowAdvance,
                    pendingRainSensitivity, pendingSnowSensitivity)
            }
        }

    // 편집 모드에서 기존 날씨/소리 설정 임시 보관
    private var pendingSoundUri        = ""
    private var pendingSoundName       = ""
    private var pendingRainAdvance     = 30
    private var pendingSnowAdvance     = 60
    private var pendingRainSensitivity = 2
    private var pendingSnowSensitivity = 2

    override fun onCreate(savedInstanceState: Bundle?) {
        enablePaperEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivityAlarmSettingBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.root.padForSystemBars(withKeyboard = true)

        b.toolbar.drawTitleWithPencil()
        b.toolbar.setNavigationOnClickListener { finish() }

        editAlarmId = intent.getIntExtra(EXTRA_ALARM_ID, -1)

        setDayChips(0b0111110)   // 신규 알람 기본값: 주중(월~금)만 선택
        setupNoRepeatChip()

        // 날씨 스위치 → 버튼 텍스트 토글
        b.switchWeather.setOnCheckedChangeListener { _, isChecked ->
            b.btnSave.text = if (isChecked) getString(R.string.action_weather_setup) else getString(R.string.action_sound_setup)
        }
        b.btnSave.text = getString(R.string.action_weather_setup)  // 기본값 ON

        // 편집 모드: 기존 알람 데이터 불러오기
        if (editAlarmId != -1) {
            viewModel.alarms.observe(this) { alarms ->
                alarms.find { it.id == editAlarmId }?.let { populate(it) }
            }
        }

        b.btnSave.setOnClickListener {
            if (b.switchWeather.isChecked) goToWeatherRain()
            else goToSoundPickerDirect()
        }
        b.btnCancel.setOnClickListener { finish() }
    }

    private fun populate(alarm: AlarmEntity) {
        b.timePicker.hour   = alarm.hour
        b.timePicker.minute = alarm.minute
        b.etLabel.setText(alarm.label)
        b.switchWeather.isChecked = alarm.weatherTrigger
        b.btnSave.text = if (alarm.weatherTrigger) getString(R.string.action_weather_setup) else getString(R.string.action_sound_setup)
        setDayChips(alarm.repeatDays)

        pendingSoundUri        = alarm.soundUri
        pendingSoundName       = alarm.soundName
        pendingRainAdvance     = alarm.rainAdvanceMin
        pendingSnowAdvance     = alarm.snowAdvanceMin
        pendingRainSensitivity = alarm.rainSensitivity
        pendingSnowSensitivity = alarm.snowSensitivity
    }

    // ─── 요일 칩 ────────────────────────────────────────────────

    private fun setDayChips(mask: Int) {
        val chips = listOf(b.chipSun, b.chipMon, b.chipTue, b.chipWed, b.chipThu, b.chipFri, b.chipSat)
        if (mask == 0) {
            chips.forEach { it.isChecked = false; it.isEnabled = false }
            b.chipNoRepeat.isChecked = true
        } else {
            chips.forEachIndexed { i, chip ->
                chip.isEnabled = true
                chip.isChecked = (mask and (1 shl i)) != 0
            }
            b.chipNoRepeat.isChecked = false
        }
    }

    private fun setupNoRepeatChip() {
        val chips = listOf(b.chipSun, b.chipMon, b.chipTue, b.chipWed, b.chipThu, b.chipFri, b.chipSat)
        b.chipNoRepeat.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) chips.forEach { it.isChecked = false; it.isEnabled = false }
            else           chips.forEach { it.isEnabled = true }
        }
        chips.forEach { chip ->
            chip.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) b.chipNoRepeat.isChecked = false
            }
        }
    }

    private fun getRepeatDays(): Int {
        if (b.chipNoRepeat.isChecked) return 0
        val chips = listOf(b.chipSun, b.chipMon, b.chipTue, b.chipWed, b.chipThu, b.chipFri, b.chipSat)
        val mask = chips.foldIndexed(0) { i, acc, chip -> if (chip.isChecked) acc or (1 shl i) else acc }
        return if (mask == 0) 0b1111111 else mask
    }

    // ─── 화면 이동 ───────────────────────────────────────────────

    private fun goToWeatherRain() {
        weatherRainLauncher.launch(
            Intent(this, WeatherRainActivity::class.java).apply {
                putExtra(WeatherRainActivity.EXTRA_RAIN_ADVANCE,     pendingRainAdvance)
                putExtra(WeatherRainActivity.EXTRA_SNOW_ADVANCE,     pendingSnowAdvance)
                putExtra(WeatherRainActivity.EXTRA_RAIN_SENSITIVITY, pendingRainSensitivity)
                putExtra(WeatherRainActivity.EXTRA_SNOW_SENSITIVITY, pendingSnowSensitivity)
                putExtra(SoundPickerActivity.EXTRA_SOUND_URI,        pendingSoundUri)
                putExtra(SoundPickerActivity.EXTRA_SOUND_NAME,       pendingSoundName)
            }
        )
    }

    private fun goToSoundPickerDirect() {
        soundPickerDirectLauncher.launch(
            Intent(this, SoundPickerActivity::class.java).apply {
                putExtra(SoundPickerActivity.EXTRA_SOUND_URI,  pendingSoundUri)
                putExtra(SoundPickerActivity.EXTRA_SOUND_NAME, pendingSoundName)
            }
        )
    }

    private fun saveAlarm(
        soundUri: String, soundName: String,
        rainAdvanceMin: Int, snowAdvanceMin: Int,
        rainSensitivity: Int, snowSensitivity: Int
    ) {
        val alarm = AlarmEntity(
            id              = if (editAlarmId != -1) editAlarmId else 0,
            hour            = b.timePicker.hour,
            minute          = b.timePicker.minute,
            repeatDays      = getRepeatDays(),
            label           = b.etLabel.text.toString().ifBlank { getString(R.string.label_default_alarm_label) },
            weatherTrigger  = b.switchWeather.isChecked,
            rainAdvanceMin  = rainAdvanceMin,
            snowAdvanceMin  = snowAdvanceMin,
            soundUri        = soundUri,
            soundName       = soundName,
            rainSensitivity = rainSensitivity,
            snowSensitivity = snowSensitivity
        )
        // 날씨 연동 알람은 저장 직전에 작동 방식 안내 다이얼로그를 띄워 명시적 동의를 받는다.
        // 법적 고지 + 사용자 인지 확인 역할.
        if (alarm.weatherTrigger) {
            showWeatherNoticeDialog(alarm)
        } else {
            persistAlarm(alarm)
        }
    }

    private fun showWeatherNoticeDialog(alarm: AlarmEntity) {
        val time = ClockText.at(alarm.hour, alarm.minute)
        val notice = DialogWeatherNoticeBinding.inflate(layoutInflater)
        notice.tvNoticeAmPm.text = ClockText.amPm(this, time)
        notice.tvNoticeTime.text = ClockText.time(time)
        notice.tvNoticeName.text = SpannableStringBuilder(alarm.label).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(getColor(R.color.ink)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(" · ").append(formatRepeatLabel(alarm.repeatDays))
        }
        // 지금 저장된 지역에 따라 날씨를 가져오는 곳이 다르다. 해외에서 알람을 고칠 때도 맞게 나온다.
        notice.tvNoticeBody.setText(when (currentRegion(this)) {
            Region.KR    -> R.string.dialog_weather_notice_body_kr
            Region.US    -> R.string.dialog_weather_notice_body_us
            Region.OTHER -> R.string.dialog_weather_notice_body_global
        })

        showPaperDialog(
            title = getString(R.string.dialog_weather_notice_title),
            content = notice.root,
            cancelable = false,
            buttons = listOf(
                DialogButton(R.string.dialog_weather_notice_ok, primary = true) { persistAlarm(alarm) },
                // 자세한 설명은 이 창 위에 겹쳐 연다.
                DialogButton(R.string.dialog_weather_notice_learn_more, keepsOpen = true) { showAdvanceDetailDialog(alarm) },
            ),
        )
    }

    /**
     * "자세히 알아보기" 탭 시 열리는 상세 다이얼로그.
     * 조회 결과에 따른 3가지 시나리오(비/눈/맑음 각각의 실제 울림 시각) + 90분 윈도우 한계 안내.
     */
    private fun showAdvanceDetailDialog(alarm: AlarmEntity) {
        val checkTime        = formatTimeOfDay(alarm.hour, alarm.minute, minusMinutes = 90)
        val alarmTime        = formatTimeOfDay(alarm.hour, alarm.minute, minusMinutes = 0)
        val rainAdvancedTime = formatTimeOfDay(alarm.hour, alarm.minute, minusMinutes = alarm.rainAdvanceMin)
        val snowAdvancedTime = formatTimeOfDay(alarm.hour, alarm.minute, minusMinutes = alarm.snowAdvanceMin)
        val detailBody = getString(
            R.string.dialog_weather_notice_detail_body,
            checkTime,              // %1$s
            alarmTime,              // %2$s
            rainAdvancedTime,       // %3$s
            snowAdvancedTime,       // %4$s
            alarm.rainAdvanceMin,   // %5$d
            alarm.snowAdvanceMin,   // %6$d
            formatRepeatLabel(alarm.repeatDays),  // %7$s
            alarm.label             // %8$s
        )
        showPaperDialog(
            title = getString(R.string.dialog_weather_notice_detail_title),
            message = highlightLabelOccurrences(detailBody, alarm.label),
            buttons = listOf(DialogButton(R.string.dialog_weather_notice_detail_close, primary = true)),
        )
    }

    private fun persistAlarm(alarm: AlarmEntity) {
        if (editAlarmId != -1) viewModel.updateAlarm(alarm)
        else viewModel.addAlarm(alarm)
        // 메인 화면이 이 알람에 필요한 권한만 이어서 묻도록 알려 준다.
        setResult(RESULT_OK, Intent().putExtra(EXTRA_SAVED_WEATHER_LINKED, alarm.weatherTrigger))
        finish()
    }

    /**
     * 다이얼로그 본문에서 알람명(label) 위치를 굵게 강조.
     * 문자열 리소스에서 %8$s 앞뒤로 \u200B(zero-width space) 마커를 씌워놨기 때문에,
     * 마커 페어 사이의 구간만 굵게 하면 "알람" 같은 공통 단어가 label 로 설정돼도
     * 본문 내 다른 "알람" 들은 건드리지 않는다.
     */
    private fun highlightLabelOccurrences(body: String, label: String): CharSequence {
        val spannable = SpannableStringBuilder(body)
        if (label.isBlank()) return spannable
        val marker = '\u200B'
        var i = 0
        while (i < body.length) {
            val start = body.indexOf(marker, i)
            if (start < 0) break
            val end = body.indexOf(marker, start + 1)
            if (end < 0) break
            // [start+1 .. end) 구간이 실제 label 본문. 마커 자체는 invisible 이라 남겨둬도 무방.
            spannable.setSpan(
                StyleSpan(Typeface.BOLD),
                start + 1, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            i = end + 1
        }
        return spannable
    }

    /**
     * repeatDays 비트마스크를 사용자 친화적 라벨로 변환.
     *   0                 → "한 번만" / "(one-time)"
     *   0b1111111 (127)   → "매일" / "every day"
     *   0b0111110 (62)    → "평일(월~금)" / "on weekdays"
     *   0b1000001 (65)    → "주말(토·일)" / "on weekends"
     *   기타              → 선택 요일을 "·"로 연결 (예: "월·수·금")
     */
    private fun formatRepeatLabel(repeatDays: Int): String = when (repeatDays) {
        0         -> getString(R.string.dialog_repeat_once)
        0b1111111 -> getString(R.string.dialog_repeat_every_day)
        0b0111110 -> getString(R.string.dialog_repeat_weekdays)
        0b1000001 -> getString(R.string.dialog_repeat_weekends)
        else -> {
            // bit0=일, bit1=월, ..., bit6=토
            val dayNames = listOf(
                getString(R.string.day_sun),
                getString(R.string.day_mon),
                getString(R.string.day_tue),
                getString(R.string.day_wed),
                getString(R.string.day_thu),
                getString(R.string.day_fri),
                getString(R.string.day_sat)
            )
            dayNames
                .filterIndexed { i, _ -> (repeatDays and (1 shl i)) != 0 }
                .joinToString("·")
        }
    }

    /** 알람 시각에서 [minusMinutes] 를 뺀 시각. 전날로 넘어가도 시각만 보여 준다 ("오전 12:30" - 90 → "오후 11:00"). */
    private fun formatTimeOfDay(hour: Int, minute: Int, minusMinutes: Int): String =
        ClockText.full(this, ClockText.at(hour, minute) - minusMinutes * 60_000L)
}

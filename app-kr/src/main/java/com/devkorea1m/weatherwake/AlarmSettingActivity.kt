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
import androidx.core.view.isVisible
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.databinding.ActivityAlarmSettingBinding
import com.devkorea1m.weatherwake.databinding.DialogWeatherNoticeBinding
import com.devkorea1m.weatherwake.sound.SoundPickerActivity
import com.devkorea1m.weatherwake.util.DateTimeUtils
import com.devkorea1m.weatherwake.viewmodel.AlarmViewModel
import com.devkorea1m.weatherwake.weather.WeatherRainActivity
import java.time.LocalDate

class AlarmSettingActivity : PaperActivity() {

    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"

        /** 결과 Intent: 저장한 알람이 날씨 연동인지 (Boolean) */
        const val EXTRA_SAVED_WEATHER_LINKED = "saved_weather_linked"

        private const val STATE_REPEAT_ANCHOR = "repeat_anchor"
        private const val STATE_TIME = "time"
        private const val STATE_WEATHER = "weather"
        private const val STATE_SOUND = "sound"
        private const val STATE_POPULATED = "populated"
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
                val rainAdvance     = result.data?.getIntExtra(WeatherRainActivity.EXTRA_RAIN_ADVANCE, draft.rainAdvanceMin) ?: draft.rainAdvanceMin
                val snowAdvance     = result.data?.getIntExtra(WeatherRainActivity.EXTRA_SNOW_ADVANCE, draft.snowAdvanceMin) ?: draft.snowAdvanceMin
                val rainSensitivity = result.data?.getIntExtra(WeatherRainActivity.EXTRA_RAIN_SENSITIVITY, draft.rainSensitivity) ?: draft.rainSensitivity
                val snowSensitivity = result.data?.getIntExtra(WeatherRainActivity.EXTRA_SNOW_SENSITIVITY, draft.snowSensitivity) ?: draft.snowSensitivity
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
                    draft.rainAdvanceMin, draft.snowAdvanceMin,
                    draft.rainSensitivity, draft.snowSensitivity)
            }
        }

    /**
     * 다음 화면들로 넘길 날씨·소리 설정. 새 알람은 [AlarmEntity] 의 처음 값, 고칠 때는 그 알람의 값이다.
     * 처음 값을 이 화면에 따로 적지 않는다. 예전에 따로 적은 30분·1시간이 남아 바뀐 처음 값을 덮었다.
     */
    private var draft = AlarmEntity(hour = 0, minute = 0)

    /** 고칠 알람을 화면에 옮겼는지. 고치는 사이 날씨 확인으로 DB 가 바뀌어도 고르던 내용을 덮지 않는다. */
    private var populated = false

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
        setupRepeat()

        // 날씨 스위치 → 버튼 텍스트 토글
        b.switchWeather.setOnCheckedChangeListener { _, isChecked ->
            b.btnSave.text = if (isChecked) getString(R.string.action_weather_setup) else getString(R.string.action_sound_setup)
        }
        b.btnSave.text = getString(R.string.action_weather_setup)  // 기본값 ON

        // 편집 모드: 기존 알람 데이터 불러오기
        if (editAlarmId != -1) {
            viewModel.alarms.observe(this) { alarms ->
                if (!populated) alarms.find { it.id == editAlarmId }?.let { populate(it) }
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
        showRepeat(alarm)

        draft = alarm
        populated = true
    }

    // ─── 반복 ──────────────────────────────────────────────────

    private val dayChips get() = listOf(b.chipSun, b.chipMon, b.chipTue, b.chipWed, b.chipThu, b.chipFri, b.chipSat)

    /** 격주·격일의 첫날로 고를 수 있는 두 날짜. 빠른 날이 먼저다. */
    private var firstDays: List<LocalDate> = emptyList()

    /** 격주·격일의 기준 날짜. null 이면 아직 고르지 않아 빠른 날을 쓴다. */
    private var repeatAnchor: Long? = null

    private fun showRepeat(alarm: AlarmEntity) {
        b.chipGroupRepeat.check(when {
            alarm.repeatDays == 0 -> R.id.chipNoRepeat
            alarm.repeatMode == AlarmEntity.BIWEEKLY -> R.id.chipBiweekly
            alarm.repeatMode == AlarmEntity.EVERY_OTHER_DAY -> R.id.chipEveryOtherDay
            else -> R.id.chipWeekly
        })
        if (alarm.repeatDays != 0 && alarm.repeatMode != AlarmEntity.EVERY_OTHER_DAY) setDayChips(alarm.repeatDays)
        repeatAnchor = alarm.repeatAnchor.takeIf { RepeatText.needsFirstDay(alarm) }
        refreshRepeat()
    }

    private fun setDayChips(mask: Int) =
        dayChips.forEachIndexed { i, chip -> chip.isChecked = (mask and (1 shl i)) != 0 }

    private fun setupRepeat() {
        b.chipGroupRepeat.setOnCheckedStateChangeListener { _, _ ->
            repeatAnchor = null   // 격주의 기준 날짜는 격일에서 뜻이 다르다
            refreshRepeat()
        }
        dayChips.forEach { it.setOnCheckedChangeListener { _, _ -> refreshRepeat() } }
        b.timePicker.onChange = ::refreshRepeat
        listOf(b.chipFirstDay1, b.chipFirstDay2).forEachIndexed { i, chip ->
            chip.setOnClickListener { repeatAnchor = firstDays.getOrNull(i)?.toEpochDay() }
        }
        refreshRepeat()
    }

    /** 고른 반복에 맞는 칸만 보여 주고, 첫날 두 개를 요일과 시각에 맞춰 다시 쓴다. */
    private fun refreshRepeat() {
        val alarm = withRepeat(AlarmEntity(hour = b.timePicker.targetHour, minute = b.timePicker.targetMinute))
        b.chipGroupDays.isVisible = b.chipWeekly.isChecked || b.chipBiweekly.isChecked
        val needsFirstDay = RepeatText.needsFirstDay(alarm)
        b.groupFirstDay.isVisible = needsFirstDay
        if (!needsFirstDay) return

        firstDays = DateTimeUtils.firstDayChoices(alarm)
        b.chipFirstDay1.text = RepeatText.date(this, firstDays[0])
        b.chipFirstDay2.text = RepeatText.date(this, firstDays[1])
        // 이미 고른 쪽은 요일이나 시각을 바꿔도 같은 주(같은 차례)로 남긴다.
        val second = repeatAnchor != null && DateTimeUtils.ringsOn(alarm, firstDays[1])
        b.chipGroupFirstDay.check(if (second) R.id.chipFirstDay2 else R.id.chipFirstDay1)
    }

    /** 화면에서 고른 반복을 [alarm] 에 담는다. */
    private fun withRepeat(alarm: AlarmEntity): AlarmEntity {
        val mask = dayChips.foldIndexed(0) { i, acc, chip -> if (chip.isChecked) acc or (1 shl i) else acc }
        val days = if (mask == 0) 0b1111111 else mask
        return when {
            b.chipNoRepeat.isChecked -> alarm.copy(repeatDays = 0)
            b.chipEveryOtherDay.isChecked -> alarm.copy(repeatDays = 0b1111111, repeatMode = AlarmEntity.EVERY_OTHER_DAY)
            b.chipBiweekly.isChecked -> alarm.copy(repeatDays = days, repeatMode = AlarmEntity.BIWEEKLY)
            else -> alarm.copy(repeatDays = days)
        }.let { repeat ->
            if (!RepeatText.needsFirstDay(repeat)) repeat
            else repeat.copy(repeatAnchor = repeatAnchor ?: DateTimeUtils.firstDayChoices(repeat).first().toEpochDay())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        repeatAnchor?.let { outState.putLong(STATE_REPEAT_ANCHOR, it) }
        // 화면을 돌리거나 다음 화면에 있는 동안 이 화면이 다시 만들어져도 고른 시각과 설정이 남게 한다.
        outState.putIntArray(STATE_TIME, intArrayOf(b.timePicker.targetHour, b.timePicker.targetMinute))
        outState.putIntArray(STATE_WEATHER, with(draft) { intArrayOf(rainAdvanceMin, snowAdvanceMin, rainSensitivity, snowSensitivity) })
        outState.putStringArray(STATE_SOUND, arrayOf(draft.soundUri, draft.soundName))
        outState.putBoolean(STATE_POPULATED, populated)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        populated = savedInstanceState.getBoolean(STATE_POPULATED)
        savedInstanceState.getIntArray(STATE_TIME)?.let { (hour, minute) ->
            b.timePicker.hour = hour
            b.timePicker.minute = minute
        }
        val (rain, snow, rainLevel, snowLevel) = savedInstanceState.getIntArray(STATE_WEATHER) ?: return
        val (uri, name) = savedInstanceState.getStringArray(STATE_SOUND) ?: return
        draft = draft.copy(rainAdvanceMin = rain, snowAdvanceMin = snow, rainSensitivity = rainLevel,
            snowSensitivity = snowLevel, soundUri = uri, soundName = name)
        if (savedInstanceState.containsKey(STATE_REPEAT_ANCHOR)) repeatAnchor = savedInstanceState.getLong(STATE_REPEAT_ANCHOR)
        refreshRepeat()
    }

    // ─── 화면 이동 ───────────────────────────────────────────────

    private fun goToWeatherRain() {
        weatherRainLauncher.launch(
            Intent(this, WeatherRainActivity::class.java).apply {
                putExtra(WeatherRainActivity.EXTRA_RAIN_ADVANCE,     draft.rainAdvanceMin)
                putExtra(WeatherRainActivity.EXTRA_SNOW_ADVANCE,     draft.snowAdvanceMin)
                putExtra(WeatherRainActivity.EXTRA_RAIN_SENSITIVITY, draft.rainSensitivity)
                putExtra(WeatherRainActivity.EXTRA_SNOW_SENSITIVITY, draft.snowSensitivity)
                putExtra(SoundPickerActivity.EXTRA_SOUND_URI,        draft.soundUri)
                putExtra(SoundPickerActivity.EXTRA_SOUND_NAME,       draft.soundName)
            }
        )
    }

    private fun goToSoundPickerDirect() {
        soundPickerDirectLauncher.launch(
            Intent(this, SoundPickerActivity::class.java).apply {
                putExtra(SoundPickerActivity.EXTRA_SOUND_URI,  draft.soundUri)
                putExtra(SoundPickerActivity.EXTRA_SOUND_NAME, draft.soundName)
            }
        )
    }

    private fun saveAlarm(
        soundUri: String, soundName: String,
        rainAdvanceMin: Int, snowAdvanceMin: Int,
        rainSensitivity: Int, snowSensitivity: Int
    ) {
        val alarm = withRepeat(AlarmEntity(
            id              = if (editAlarmId != -1) editAlarmId else 0,
            hour            = b.timePicker.hour,
            minute          = b.timePicker.minute,
            label           = b.etLabel.text.toString().ifBlank { getString(R.string.label_default_alarm_label) },
            weatherTrigger  = b.switchWeather.isChecked,
            rainAdvanceMin  = rainAdvanceMin,
            snowAdvanceMin  = snowAdvanceMin,
            soundUri        = soundUri,
            soundName       = soundName,
            rainSensitivity = rainSensitivity,
            snowSensitivity = snowSensitivity
        ))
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
            append(" · ").append(RepeatText.onCard(this@AlarmSettingActivity, alarm))
        }
        // 지금 저장된 지역에 따라 날씨를 가져오는 곳이 다르다. 해외에서 알람을 고칠 때도 맞게 나온다.
        notice.tvNoticeBody.text = WeatherSourceText.sentence(
            this, WeatherSourceText.planned(this),
            many = R.string.dialog_weather_notice_body, single = R.string.dialog_weather_notice_body_single
        )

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
            RepeatText.pattern(this, alarm),  // %7$s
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

    /** 알람 시각에서 [minusMinutes] 를 뺀 시각. 전날로 넘어가도 시각만 보여 준다 ("오전 12:30" - 90 → "오후 11:00"). */
    private fun formatTimeOfDay(hour: Int, minute: Int, minusMinutes: Int): String =
        ClockText.full(this, ClockText.at(hour, minute) - minusMinutes * 60_000L)
}

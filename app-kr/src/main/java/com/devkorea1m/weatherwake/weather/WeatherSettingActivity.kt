package com.devkorea1m.weatherwake.weather

import com.devkorea1m.weatherwake.PaperActivity
import android.content.Intent
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.res.ResourcesCompat
import com.devkorea1m.weatherwake.FontSpan
import com.devkorea1m.weatherwake.R
import com.devkorea1m.weatherwake.drawTitleWithPencil
import com.devkorea1m.weatherwake.databinding.ActivityWeatherSettingBinding
import com.devkorea1m.weatherwake.domain.Region
import com.devkorea1m.weatherwake.enablePaperEdgeToEdge
import com.devkorea1m.weatherwake.padForSystemBars
import com.devkorea1m.weatherwake.util.AlarmConstants
import com.devkorea1m.weatherwake.util.currentRegion

/** 앞당길 시간과 민감도를 고르는 화면. 비([WeatherRainActivity])와 눈([WeatherSnowActivity])이 함께 쓴다. */
abstract class WeatherSettingActivity : PaperActivity() {

    /** 고르는 카드 한 장 */
    protected class Level(@DrawableRes val picture: Int, @StringRes val threshold: Int, @StringRes val description: Int)

    @get:StringRes protected abstract val subtitle: Int
    @get:StringRes protected abstract val question: Int
    @get:StringRes protected abstract val nextText: Int
    protected abstract val levels: List<Level>       // 아주 민감, 민감, 보통, 둔감 순
    protected abstract val advanceExtra: String
    protected abstract val sensitivityExtra: String
    protected abstract val defaultAdvanceMin: Int

    /** 다음 단계로 간다. 고른 값은 [selectedAdvanceMin] 과 [selectedSensitivity]. */
    protected abstract fun goNext()

    private lateinit var b: ActivityWeatherSettingBinding
    private val levelCards get() = listOf(b.levelVery, b.levelSensitive, b.levelNormal, b.levelLow)

    // 다음 화면에서 돌아올 때 이 화면이 다시 만들어질 수 있어, 화면이 아니라 여기 값을 쓴다.
    private var advanceIndex = 0
    protected var selectedSensitivity = DEFAULT_SENSITIVITY   // 0=아주 민감 1=민감 2=보통 3=둔감
        private set
    protected val selectedAdvanceMin: Int get() = AlarmConstants.ADVANCE_OPTIONS.getOrElse(advanceIndex) { defaultAdvanceMin }

    override fun onCreate(savedInstanceState: Bundle?) {
        enablePaperEdgeToEdge()
        super.onCreate(savedInstanceState)
        advanceIndex = savedInstanceState?.getInt(STATE_ADVANCE)
            ?: AlarmConstants.ADVANCE_OPTIONS.indexOf(intent.getIntExtra(advanceExtra, defaultAdvanceMin)).coerceAtLeast(0)
        selectedSensitivity = savedInstanceState?.getInt(STATE_SENSITIVITY)
            ?: intent.getIntExtra(sensitivityExtra, DEFAULT_SENSITIVITY)

        b = ActivityWeatherSettingBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.padForSystemBars()
        b.toolbar.setSubtitle(subtitle)
        b.toolbar.drawTitleWithPencil()
        b.toolbar.setNavigationOnClickListener { finish() }

        b.spinnerAdvance.adapter = AdvanceAdapter()
        b.spinnerAdvance.setSelection(advanceIndex)
        b.spinnerAdvance.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                advanceIndex = position
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        b.tvQuestion.setText(question)
        levelCards.forEachIndexed { i, card ->
            card.ivLevel.setImageResource(levels[i].picture)
            card.tvName.setText(LEVEL_NAMES[i])
            card.tvThreshold.setText(levels[i].threshold)
            card.tvDescription.setText(levels[i].description)
            card.root.setOnClickListener { selectLevel(i) }
        }
        selectLevel(selectedSensitivity)

        // 날씨를 어디서 가져오는지는 지역마다 다르다.
        b.tvWeatherInfo.setText(when (currentRegion(this)) {
            Region.KR    -> R.string.label_weather_info_kr
            Region.US    -> R.string.label_weather_info_us
            Region.OTHER -> R.string.label_weather_info_global
        })

        b.btnBack.setOnClickListener { finish() }
        b.btnNext.setText(nextText)
        b.btnNext.setOnClickListener { goNext() }
    }

    private fun selectLevel(level: Int) {
        selectedSensitivity = level
        levelCards.forEachIndexed { i, card -> card.root.isSelected = i == level }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_ADVANCE, advanceIndex)
        outState.putInt(STATE_SENSITIVITY, selectedSensitivity)
    }

    /** 이 화면이 받은 값 중 [keys] 를 그대로 다음 화면이나 앞 화면으로 넘긴다. */
    protected fun Intent.passInts(vararg keys: Pair<String, Int>) = apply {
        keys.forEach { (key, default) -> putExtra(key, this@WeatherSettingActivity.intent.getIntExtra(key, default)) }
    }

    /** 고른 값은 숫자를 크게, 펼친 목록은 보통 글자로 보여 준다. */
    private inner class AdvanceAdapter : ArrayAdapter<String>(
        this@WeatherSettingActivity, R.layout.item_advance, AlarmConstants.getAdvanceLabelsFull(this@WeatherSettingActivity)
    ) {
        private val numberFont = ResourcesCompat.getFont(context, R.font.text_heavy)

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            (super.getView(position, convertView, parent) as TextView).apply { text = withBigNumber(getItem(position).orEmpty()) }

        override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(context).inflate(R.layout.item_advance_option, parent, false)
            return (view as TextView).apply { text = getItem(position) }
        }

        private fun withBigNumber(label: String): CharSequence {
            val number = Regex("\\d+").find(label)?.value ?: return SpannableStringBuilder(label).apply {
                setSpan(AbsoluteSizeSpan(sp(26f)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return SpannableStringBuilder(number).apply {
                setSpan(FontSpan(numberFont), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(AbsoluteSizeSpan(sp(38f)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(' ').append(label.substringAfter(number).trim())
            }
        }

        private fun sp(value: Float) = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics
        ).toInt()
    }

    private companion object {
        const val DEFAULT_SENSITIVITY = 2
        const val STATE_ADVANCE = "advance_index"
        const val STATE_SENSITIVITY = "sensitivity"
        val LEVEL_NAMES = listOf(
            R.string.sensitivity_very_label, R.string.sensitivity_sensitive_label,
            R.string.sensitivity_normal_recommended, R.string.sensitivity_low_label,
        )
    }
}

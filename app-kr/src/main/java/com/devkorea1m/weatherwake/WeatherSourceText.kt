package com.devkorea1m.weatherwake

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ClickableSpan
import android.view.View
import androidx.annotation.StringRes
import com.devkorea1m.weatherwake.domain.WeatherSource
import com.devkorea1m.weatherwake.runtime.WeatherWakeRuntime
import com.devkorea1m.weatherwake.util.LocationHelper

/**
 * 날씨를 준 기관을 화면에 적는 문구.
 *
 * 기관 이름만 적고 나라 이름은 적지 않는다. 위치로 알아낸 나라를 화면에 쓰면 분쟁 지역에서
 * 문제가 된다.
 */
object WeatherSourceText {

    @StringRes
    private fun nameOf(source: WeatherSource): Int = when (source) {
        WeatherSource.KMA -> R.string.weather_attribution_kma
        WeatherSource.NWS -> R.string.weather_attribution_nws
        WeatherSource.OWM -> R.string.weather_attribution_owm
    }

    /** 문구 속 글자 → 열 주소 */
    private fun linksOf(context: Context, source: WeatherSource): Map<String, String> = when (source) {
        WeatherSource.KMA -> mapOf(context.getString(nameOf(source)) to "https://data.kma.go.kr")
        WeatherSource.NWS -> mapOf(context.getString(nameOf(source)) to "https://www.weather.gov")
        WeatherSource.OWM -> mapOf(context.getString(nameOf(source)) to "https://openweathermap.org")
    }

    /** 저장된 위치에서 물어볼 기관. 위치를 아직 정하지 않았으면 처음 낸 시장의 기관. */
    fun planned(context: Context): Set<WeatherSource> {
        val saved = LocationHelper.getSavedLocation(context)
            ?: return setOf(WeatherSource.KMA, WeatherSource.OWM)
        return WeatherWakeRuntime.weatherProvider.sourcesFor(saved.lat, saved.lon)
    }

    /** 기관 수에 맞는 문장에 이름을 넣는다. [sources] 가 비면(시험용 날씨) OpenWeatherMap 으로 적는다. */
    fun sentence(
        context: Context,
        sources: Set<WeatherSource>,
        @StringRes many: Int,
        @StringRes single: Int
    ): String {
        val known = sources.ifEmpty { setOf(WeatherSource.OWM) }
        val names = known.sorted().joinToString(" + ") { context.getString(nameOf(it)) }
        return context.getString(if (known.size > 1) many else single, names)
    }

    fun attribution(context: Context, sources: Set<WeatherSource>, openUrl: (String) -> Unit): CharSequence {
        val text = SpannableString(
            sentence(context, sources, R.string.weather_attribution, R.string.weather_attribution_single)
        )
        sources.ifEmpty { setOf(WeatherSource.OWM) }.flatMap { linksOf(context, it).entries }.forEach { (word, url) ->
            val start = text.indexOf(word)
            if (start >= 0) text.setSpan(PlainLink { openUrl(url) }, start, start + word.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return text
    }

    /** 파란색과 밑줄 없이 둘레 글자와 같아 보이는 링크 */
    private class PlainLink(private val onTap: () -> Unit) : ClickableSpan() {
        override fun onClick(widget: View) = onTap()
        override fun updateDrawState(ds: TextPaint) { ds.isUnderlineText = false }
    }
}

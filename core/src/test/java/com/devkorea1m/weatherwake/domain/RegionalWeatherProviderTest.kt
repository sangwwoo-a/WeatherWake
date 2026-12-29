package com.devkorea1m.weatherwake.domain

import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.data.model.WeatherConditionType.CLEAR
import com.devkorea1m.weatherwake.data.model.WeatherConditionType.RAIN
import com.devkorea1m.weatherwake.data.model.WeatherConditionType.SNOW
import com.devkorea1m.weatherwake.data.repository.AppResult
import com.devkorea1m.weatherwake.domain.WeatherSource.KMA
import com.devkorea1m.weatherwake.domain.WeatherSource.NWS
import com.devkorea1m.weatherwake.domain.WeatherSource.OWM
import com.devkorea1m.weatherwake.worker.CheckOutcome
import com.devkorea1m.weatherwake.worker.WeatherCheckRules
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 실제 국경 자료 + 가짜 기관으로, 위치에서 앞당김 판단까지 이어서 본다. */
class RegionalWeatherProviderTest {

    private class Fake(
        private val source: WeatherSource,
        var answer: AppResult<WeatherSnapshot>? = null,   // null 이면 끝내 답하지 않는다
    ) : WeatherProvider {
        var calls = 0
        override fun sourcesFor(lat: Double, lon: Double) = setOf(source)
        override suspend fun getCurrentWeather(lat: Double, lon: Double) = reply()
        override suspend fun getForecastAt(lat: Double, lon: Double, targetEpochMs: Long) = reply()
        private suspend fun reply(): AppResult<WeatherSnapshot> {
            calls++
            return answer ?: run { delay(60_000); error("시간 초과가 먼저 나야 한다") }
        }
        fun says(type: WeatherConditionType, mm: Float? = null, city: String = "", country: String? = null) {
            answer = AppResult.Success(WeatherSnapshot(
                conditionType = type, description = "", tempCelsius = 1.0, cityName = city, cityCountry = country,
                rainMmh = mm.takeIf { type == RAIN }, snowMmh = mm.takeIf { type == SNOW }, sources = setOf(source)
            ))
        }
        fun fails() { answer = AppResult.Error(IllegalStateException("$source"), "$source 실패") }
    }

    private val kma = Fake(KMA).apply { says(CLEAR) }
    private val nws = Fake(NWS).apply { says(CLEAR) }
    // 국경에 닿는 두 번째 기관의 자리. 앱에는 아직 캐나다 기관이 없어 출처 이름은 KMA 를 빌린다.
    private val other = Fake(KMA).apply { says(CLEAR) }
    private val owm = Fake(OWM).apply { says(CLEAR) }
    private val provider = RegionalWeatherProvider(mapOf("KR" to kma, "US" to nws, "CA" to other), owm)

    private val alarm = AlarmEntity(id = 1, hour = 7, minute = 0, rainAdvanceMin = 15, snowAdvanceMin = 30)

    private fun forecast(place: Pair<Double, Double>) =
        runBlocking { provider.getForecastAt(place.first, place.second, 0L) }

    private fun ok(place: Pair<Double, Double>) = (forecast(place) as AppResult.Success).data

    private fun decide(place: Pair<Double, Double>) = WeatherCheckRules.decide(ok(place), alarm, 90)

    private val seoul = 37.5665 to 126.9780
    private val tsushima = 34.2000 to 129.2875
    private val windsor = 42.3149 to -83.0364
    private val detroit = 42.3314 to -83.0458
    private val vancouver = 49.2827 to -123.1207

    @Test fun `좌표마다 맞는 기관에 묻는다`() {
        fun asked(place: Pair<Double, Double>) = provider.sourcesFor(place.first, place.second)
        assertEquals(setOf(KMA, OWM), asked(seoul))
        assertEquals(setOf(KMA, OWM), asked(37.2414 to 131.8669))
        assertEquals(setOf(KMA, OWM), asked(37.7599 to 126.7802))
        assertEquals(setOf(OWM), asked(tsushima))
        assertEquals(setOf(KMA, OWM), asked(vancouver))
        assertEquals(setOf(KMA, NWS, OWM), asked(windsor))
        assertEquals(setOf(KMA, NWS, OWM), asked(detroit))
        assertEquals(setOf(OWM), asked(0.0 to -140.0))
    }

    @Test fun `묻지 않을 기관은 부르지 않는다`() {
        ok(tsushima)
        assertEquals(listOf(0, 0, 0, 1), listOf(kma, nws, other, owm).map { it.calls })
    }

    @Test fun `국경에서는 어느 한 곳만 비나 눈이어도 앞당긴다`() {
        for (place in listOf(windsor, detroit)) for (who in listOf(nws, other, owm)) for (type in listOf(RAIN, SNOW)) {
            listOf(nws, other, owm).forEach { it.says(CLEAR) }
            who.says(type, 5f)
            assertEquals(type to CheckOutcome.ADVANCED, decide(place))
        }
    }

    @Test fun `모두 맑으면 앞당기지 않는다`() = assertEquals(CLEAR to CheckOutcome.CLEAR, decide(windsor))

    @Test fun `한 곳은 약한 비 다른 곳은 큰 눈이면 눈으로 앞당긴다`() {
        other.says(RAIN, 0.1f)
        nws.says(SNOW, 8f)
        assertEquals(SNOW to CheckOutcome.ADVANCED, decide(windsor))
    }

    @Test fun `강수량을 비워 둔 혼합 강수를 다른 곳의 적은 강수량이 덮지 않는다`() {
        kma.says(RAIN, null)
        owm.says(RAIN, 0.2f)
        assertEquals(RAIN to CheckOutcome.ADVANCED, decide(seoul))
    }

    @Test fun `모두 민감도에 못 미치는 비면 앞당기지 않는다`() {
        kma.says(RAIN, 0.1f)
        owm.says(RAIN, 0.3f)
        assertEquals(RAIN to CheckOutcome.BELOW_THRESHOLD, decide(seoul))
    }

    @Test fun `기상청 자료가 없으면 OpenWeatherMap 으로 판단하고 출처도 그렇게 적는다`() {
        kma.fails()
        owm.says(RAIN, 2f)
        assertEquals(RAIN to CheckOutcome.ADVANCED, decide(seoul))
        assertEquals(setOf(OWM), ok(seoul).sources)
    }

    @Test fun `한 곳만 답해도 날씨 문장이 비지 않는다`() {
        owm.fails()
        for (type in listOf(CLEAR, RAIN, SNOW)) {
            other.says(type)
            assertTrue("$type", ok(vancouver).description.isNotBlank())
        }
    }

    @Test fun `모두 실패하면 맑음이 아니라 실패다`() {
        kma.fails(); owm.fails()
        assertFalse(forecast(seoul) is AppResult.Success)
    }

    @Test fun `답이 없는 기관은 12초 뒤에 빼고 판단한다`() {
        kma.answer = null
        owm.says(SNOW, 5f)
        assertEquals(SNOW to CheckOutcome.ADVANCED, decide(seoul))
    }

    @Test fun `좌표의 나라가 아닌 지명은 쓰지 않는다`() {
        owm.says(CLEAR, city = "Changyŏn", country = "KP")
        assertEquals("", ok(37.9667 to 124.7167).cityName)          // 백령도
        owm.says(CLEAR, city = "Seoul", country = "KR")
        assertEquals("Seoul", ok(seoul).cityName)
        nws.says(CLEAR, city = "Detroit, MI", country = "US")
        owm.says(CLEAR, city = "Windsor", country = "CA")
        assertEquals("Windsor", ok(windsor).cityName)
    }

    @Test fun `나라 이름만 온 지명은 쓰지 않는다`() {
        owm.says(CLEAR, city = "Japan", country = "JP")
        assertEquals("", ok(tsushima).cityName)
    }

    @Test fun `기온은 있는 쪽의 값을 쓴다`() {
        kma.answer = AppResult.Success(WeatherSnapshot(RAIN, "", null, "", sources = setOf(KMA)))
        assertEquals(1.0, ok(seoul).tempCelsius!!, 0.0)
        owm.fails()
        assertNull(ok(seoul).tempCelsius)
        assertTrue(ok(seoul).conditionType == RAIN)
    }
}

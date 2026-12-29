package com.devkorea1m.weatherwake.data.kma

import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.data.repository.AppResult
import com.devkorea1m.weatherwake.domain.WeatherSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 값은 2026-12-29 에 실제 기상청 서버가 준 응답을 옮긴 것이다. */
class KmaWeatherProviderTest {

    private val hourMs = 3_600_000L
    /** 정시에서 20분 지난 알람 시각 */
    private val alarmMs = (System.currentTimeMillis() / hourMs + 2) * hourMs + 20 * 60_000L

    // ─── 예보 ───

    @Test fun `쓰시마 예보처럼 강수형태가 -999 이고 기온이 -99 면 자료 없음`() =
        assertNoData(forecast("PTY" to "-999", "RN1" to "강수없음", "T1H" to "-99", "SKY" to "-999"))

    @Test fun `빈 예보는 맑음이 아니라 자료 없음`() = assertNoData(forecastOf(emptyList()))

    @Test fun `강수형태가 빠진 예보는 자료 없음`() = assertNoData(forecast("T1H" to "4", "RN1" to "강수없음"))

    @Test fun `기준값 900 이상과 -900 이하는 자료 없음`() {
        for (bad in listOf("900", "999", "998.9", "-900", "-998.9", "-999")) {
            assertNoData(forecast("PTY" to bad, "T1H" to "4"))
            assertNoData(forecast("PTY" to "0", "T1H" to bad))
        }
    }

    @Test fun `알람 시각이 없는 예보로 대신 판단하지 않는다`() =
        assertNoData(forecastOf(items(alarmMs + 4 * hourMs, "PTY" to "0", "T1H" to "4")))

    @Test fun `소나기는 비다`() =
        assertEquals(WeatherConditionType.RAIN, forecast("PTY" to "4", "RN1" to "3.0mm", "T1H" to "20").ok().conditionType)

    @Test fun `모르는 강수 코드는 맑음으로 보지 않는다`() = assertNoData(forecast("PTY" to "8", "T1H" to "4"))

    @Test fun `기온이 없어도 비 예보는 버리지 않는다`() {
        val snap = forecast("PTY" to "1", "RN1" to "2.0mm", "T1H" to "-999").ok()
        assertEquals(WeatherConditionType.RAIN, snap.conditionType)
        assertNull(snap.tempCelsius)
    }

    @Test fun `강수량 표기를 숫자로 읽는다`() {
        fun mm(text: String) = forecast("PTY" to "1", "RN1" to text, "T1H" to "10").ok().rainMmh
        assertEquals(0.1f, mm("1mm 미만"))
        assertEquals(6.2f, mm("6.2mm"))
        assertEquals(30f, mm("30.0~50.0mm"))
        assertEquals(50f, mm("50.0mm 이상"))
        assertNull(mm("강수없음"))
        assertNull(mm("-998.9"))
    }

    @Test fun `정상 예보는 그대로 맑음`() {
        val snap = forecast("PTY" to "0", "RN1" to "강수없음", "T1H" to "4").ok()
        assertEquals(WeatherConditionType.CLEAR, snap.conditionType)
        assertEquals(4.0, snap.tempCelsius!!, 0.0)
    }

    @Test fun `항목이 늘어도 한 번에 다 받는다`() {
        val api = FakeKma()
        runBlocking { KmaWeatherProvider("k", api).getForecastAt(35.1587, 129.1604, alarmMs) }
        assertTrue("받은 줄 수 ${api.forecastRows}", api.forecastRows >= 66)
    }

    // ─── 실황 ───

    @Test fun `부산 앞바다 실황처럼 기온이 -999 면 자료 없음`() =
        assertNoData(nowcast("PTY" to "0", "RN1" to "-998.9", "T1H" to "-999"))

    @Test fun `빈 실황은 자료 없음`() = assertNoData(nowcast())

    @Test fun `실황 999 도 자료 없음`() = assertNoData(nowcast("PTY" to "0", "RN1" to "0", "T1H" to "999"))

    @Test fun `기상청 오류 코드는 자료 없음`() = assertNoData(
        runBlocking { KmaWeatherProvider("k", FakeKma(code = "03")).getCurrentWeather(37.5665, 126.978) }
    )

    // ─── 도우미 ───

    private fun assertNoData(result: AppResult<WeatherSnapshot>) =
        assertTrue("자료 없음이어야 하는데 $result", result !is AppResult.Success)

    private fun AppResult<WeatherSnapshot>.ok(): WeatherSnapshot {
        assertTrue("성공이어야 하는데 $this", this is AppResult.Success)
        return (this as AppResult.Success).data
    }

    private fun nowcast(vararg values: Pair<String, String>) = runBlocking {
        val items = values.map { (c, v) -> KmaItem("", "", c, 0, 0, v) }
        KmaWeatherProvider("k", FakeKma(now = items)).getCurrentWeather(35.05, 129.25)
    }

    private fun forecast(vararg values: Pair<String, String>) = forecastOf(items(alarmMs, *values))

    private fun forecastOf(items: List<KmaForecastItem>) = runBlocking {
        KmaWeatherProvider("k", FakeKma(forecast = items)).getForecastAt(34.2, 129.2875, alarmMs)
    }

    private fun items(atMs: Long, vararg values: Pair<String, String>): List<KmaForecastItem> {
        fun kst(pattern: String) = SimpleDateFormat(pattern, Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("Asia/Seoul") }.format(Date(atMs))
        return values.map { (c, v) -> KmaForecastItem("", "", c, kst("yyyyMMdd"), kst("HH") + "00", v, 0, 0) }
    }

    private class FakeKma(
        private val code: String = "00",
        private val now: List<KmaItem> = emptyList(),
        private val forecast: List<KmaForecastItem> = emptyList(),
    ) : KmaApiService {
        var forecastRows = 0

        override suspend fun getUltraShortNowcast(
            serviceKey: String, pageNo: Int, numOfRows: Int, dataType: String,
            baseDate: String, baseTime: String, nx: Int, ny: Int
        ) = KmaResponse(KmaResponseBody(KmaHeader(code, ""), KmaBody(KmaItems(now))))

        override suspend fun getUltraShortForecast(
            serviceKey: String, pageNo: Int, numOfRows: Int, dataType: String,
            baseDate: String, baseTime: String, nx: Int, ny: Int
        ): KmaForecastResponse {
            forecastRows = numOfRows
            return KmaForecastResponse(KmaForecastBody(KmaHeader(code, ""), KmaForecastInnerBody(KmaForecastItems(forecast))))
        }
    }
}

package com.devkorea1m.weatherwake.data.kma

import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.data.repository.AppResult
import com.devkorea1m.weatherwake.domain.WeatherProvider
import com.devkorea1m.weatherwake.domain.WeatherSnapshot
import com.devkorea1m.weatherwake.domain.WeatherSource
import retrofit2.HttpException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 기상청 초단기실황 기반 [WeatherProvider].
 *
 * 초단기실황은 매시각 40분 즈음 해당 시각의 자료가 제공되므로, 호출 시점이
 * HH:40 이전이면 한 시간 앞선 base_time 으로 조회한다. (자정 직후엔 전일 2300)
 *
 * PTY(강수형태) 코드:
 *   0=없음, 1=비, 2=비/눈, 3=눈, 4=소나기, 5=빗방울, 6=빗방울눈날림, 7=눈날림
 *
 * **자료 없음:** 기상청 활용가이드(2026-10)는 +900 이상, -900 이하를 Missing 으로 정한다.
 * 관측 장비가 없는 바다나 결측일 때 온다. 빈 응답도 마찬가지다. 이때는 "맑음" 이 아니라
 * Error 를 돌려줘 다른 공급자가 판단하게 한다. 규칙은 [snapshotOf] 한 곳에 있다.
 *
 * 좌표 변환: [KmaGridConverter.toGrid] (Lambert Conformal Conic).
 */
class KmaWeatherProvider(
    private val serviceKey: String,
    private val api: KmaApiService = KmaRetrofitClient.api
) : WeatherProvider {

    override fun sourcesFor(lat: Double, lon: Double) = setOf(WeatherSource.KMA)

    override suspend fun getCurrentWeather(
        lat: Double,
        lon: Double
    ): AppResult<WeatherSnapshot> {
        return try {
            val grid = KmaGridConverter.toGrid(lat, lon)
                ?: return AppResult.Error(
                    IllegalArgumentException("coords ($lat,$lon) outside KMA grid bounds"),
                    "이 좌표는 기상청 격자 범위 밖입니다"
                )
            val (baseDate, baseTime) = resolveBaseDateTime()

            val response = api.getUltraShortNowcast(
                serviceKey = serviceKey,
                baseDate   = baseDate,
                baseTime   = baseTime,
                nx         = grid.nx,
                ny         = grid.ny
            )

            val header = response.response.header
            if (header.resultCode != "00") {
                return AppResult.NetworkError(
                    code    = header.resultCode.toIntOrNull() ?: -1,
                    message = "기상청 오류: ${header.resultMsg}"
                )
            }
            val items = response.response.body?.items?.item.orEmpty()
            items.associate { it.category to it.obsrValue }.toResult()
        } catch (e: HttpException) {
            AppResult.NetworkError(e.code(), "기상청 서버 오류 (${e.code()})")
        } catch (e: IOException) {
            AppResult.Error(e, "네트워크 연결을 확인해주세요")
        } catch (e: Exception) {
            AppResult.Error(e, "기상청 정보를 불러올 수 없어요")
        }
    }

    /** 카테고리 → 값. 실황과 예보가 같은 규칙을 쓴다. */
    private fun Map<String, String>.toResult(): AppResult<WeatherSnapshot> =
        snapshotOf(this)?.let { AppResult.Success(it) }
            ?: AppResult.Error(IllegalStateException("KMA no data: $this"), "기상청 자료가 없는 곳이에요")

    /** 판단할 자료가 없으면 null */
    private fun snapshotOf(values: Map<String, String>): WeatherSnapshot? {
        val temp = values["T1H"]?.toMeasured()
            // 자료가 없는 격자의 예보는 다른 값이 -999 여도 기온은 -99 로 온다 (2026-12-29 실제 응답).
            ?.takeIf { it > NO_FORECAST_TEMP }
        val pty = values["PTY"]?.toMeasured()?.toInt()
        val condition = when (pty) {
            0          -> WeatherConditionType.CLEAR
            1, 4, 5    -> WeatherConditionType.RAIN   // 비, 소나기, 빗방울
            2, 6       -> WeatherConditionType.RAIN   // 비/눈, 빗방울눈날림 → 안전우선 비로 분류
            3, 7       -> WeatherConditionType.SNOW   // 눈, 눈날림
            else       -> return null                 // 없거나 모르는 값을 맑음으로 보지 않는다
        }
        // 바다 격자의 실황은 기온이 -999 인데 강수형태는 0 으로 온다. 재지 않은 것이지 맑은 것이 아니다.
        // 비·눈이라고 온 값은 기온이 없어도 버리지 않는다.
        if (condition == WeatherConditionType.CLEAR && temp == null) return null

        // 혼합 강수(PTY 2/6) 는 강수량을 일부러 비운다. RN1 은 물로 환산한 양이라 젖은 눈에서
        // 작게 나와(함박눈에 0.2~0.5mm) 보통 민감도의 기준에 못 미친다. 비워 두면 강수형태만으로
        // 앞당긴다.
        val amount = if (pty == 2 || pty == 6) null else values["RN1"]?.parseMmh()

        return WeatherSnapshot(
            conditionType = condition,
            description   = kmaDescription(pty),
            tempCelsius   = temp,
            cityName      = "",   // 기상청은 지명을 주지 않는다
            rainMmh       = amount.takeIf { condition == WeatherConditionType.RAIN },
            snowMmh       = amount.takeIf { condition == WeatherConditionType.SNOW },
            sources       = setOf(WeatherSource.KMA)
        )
    }

    /** 숫자가 아니거나 기상청이 정한 Missing(+900 이상, -900 이하)이면 null */
    private fun String.toMeasured(): Double? =
        trim().toDoubleOrNull()?.takeIf { it > -MISSING && it < MISSING }

    /** "강수없음", "1mm 미만", "6.2mm", "30.0~50.0mm", "50.0mm 이상" → mm. 범위는 낮은 쪽 값 */
    private fun String.parseMmh(): Float? {
        if (contains("미만")) return 0.1f
        return LEADING_NUMBER.find(trim())?.value?.toMeasured()?.toFloat()
    }

    private fun kmaDescription(pty: Int): String = when (pty) {
        1, 4 -> "비가 내리고 있어요 ☔"
        2 -> "비/눈이 내리고 있어요 🌨"
        3 -> "눈이 내리고 있어요 ❄️"
        5 -> "빗방울이 떨어지고 있어요 💧"
        6 -> "빗방울·눈날림 🌨"
        7 -> "눈날림 🌨"
        else -> "비, 눈 감지 없음"
    }

    /** 호출 시점 기준 유효한 base_date/base_time 산출. 기준: 매시 40분 이후 해당시 자료 */
    private fun resolveBaseDateTime(now: Calendar = Calendar.getInstance(KST)): Pair<String, String> {
        val cal = (now.clone() as Calendar).apply {
            // HH:40 이전이면 1시간 이전 자료 사용
            if (get(Calendar.MINUTE) < 40) add(Calendar.HOUR_OF_DAY, -1)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return DATE_FMT.format(cal.time) to TIME_FMT.format(cal.time)
    }

    // ─── 초단기예보 (getUltraSrtFcst) 경로 ─────────────────────────────

    override suspend fun getForecastAt(
        lat: Double,
        lon: Double,
        targetEpochMs: Long
    ): AppResult<WeatherSnapshot> {
        return try {
            val grid = KmaGridConverter.toGrid(lat, lon)
                ?: return AppResult.Error(
                    IllegalArgumentException("coords ($lat,$lon) outside KMA grid bounds"),
                    "이 좌표는 기상청 격자 범위 밖입니다"
                )
            val (baseDate, baseTime) = resolveForecastBaseDateTime()

            val response = api.getUltraShortForecast(
                serviceKey = serviceKey,
                baseDate   = baseDate,
                baseTime   = baseTime,
                nx         = grid.nx,
                ny         = grid.ny
            )

            val header = response.response.header
            if (header.resultCode != "00") {
                return AppResult.NetworkError(
                    code    = header.resultCode.toIntOrNull() ?: -1,
                    message = "기상청 오류: ${header.resultMsg}"
                )
            }
            val items = response.response.body?.items?.item.orEmpty()
            items.at(targetEpochMs).toResult()
        } catch (e: HttpException) {
            AppResult.NetworkError(e.code(), "기상청 서버 오류 (${e.code()})")
        } catch (e: IOException) {
            AppResult.Error(e, "네트워크 연결을 확인해주세요")
        } catch (e: Exception) {
            AppResult.Error(e, "기상청 정보를 불러올 수 없어요")
        }
    }

    /**
     * 초단기예보 base_time 규칙:
     *   HH:30 (0030, 0130, …, 2330) 에 발표, 발표 15분 후 (HH:45) 부터 가용.
     *   → 현재 분이 45 이상이면 방금 HH:30, 44 이하면 이전 시각 HH:30 사용.
     */
    private fun resolveForecastBaseDateTime(
        now: Calendar = Calendar.getInstance(KST)
    ): Pair<String, String> {
        val cal = (now.clone() as Calendar).apply {
            if (get(Calendar.MINUTE) < 45) add(Calendar.HOUR_OF_DAY, -1)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return DATE_FMT.format(cal.time) to TIME_FMT.format(cal.time)
    }

    /**
     * [targetEpochMs] 가 속한 시각의 카테고리 → 값.
     *
     * 발표 직후에는 지금 시각이 목록에 없고 다음 시각부터 온다. 그때는 한 시간 뒤 값을 쓴다.
     * 그보다 먼 시각의 예보로는 대신하지 않는다 (빈 값 → 자료 없음).
     */
    private fun List<KmaForecastItem>.at(targetEpochMs: Long): Map<String, String> {
        fun slot(ms: Long) = DATE_FMT.format(Date(ms)) + TIME_FMT.format(Date(ms)).take(2) + "00"
        return listOf(targetEpochMs, targetEpochMs + HOUR_MS)
            .map { ms -> filter { it.fcstDate + it.fcstTime == slot(ms) } }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
            .associate { it.category to it.fcstValue }
    }

    private companion object {
        /** 기상청 활용가이드: "+900이상, -900 이하 값은 Missing 값으로 처리" */
        const val MISSING = 900.0
        const val NO_FORECAST_TEMP = -90.0
        const val HOUR_MS = 3_600_000L
        val LEADING_NUMBER = Regex("""^-?\d+(\.\d+)?""")
        val KST: TimeZone = TimeZone.getTimeZone("Asia/Seoul")
        val DATE_FMT = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = KST }
        val TIME_FMT = SimpleDateFormat("HHmm", Locale.US).apply { timeZone = KST }
    }
}

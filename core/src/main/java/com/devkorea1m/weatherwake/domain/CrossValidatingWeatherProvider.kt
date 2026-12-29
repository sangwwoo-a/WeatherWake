package com.devkorea1m.weatherwake.domain

import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.data.repository.AppResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeoutException

/**
 * 여러 공급자를 동시에 불러 하나로 합친다. **한 곳이라도** 비·눈이면 비·눈이다
 * (놓치는 것보다 한 번 더 깨우는 쪽이 낫다).
 *
 * - [providers] 는 믿는 순서. 비와 눈이 갈리면 앞선 쪽을 화면에 쓴다.
 * - 실패하거나 [PROVIDER_TIMEOUT_MS] 안에 답이 없는 곳은 뺀다. 모두 실패하면 첫 공급자의 오류.
 * - 강수량은 가장 큰 값, 기온은 앞선 공급자의 값.
 * - 원래 답은 [WeatherSnapshot.votes] 에 남긴다. 앞당길지는 이것을 하나씩 보고 정한다.
 */
class CrossValidatingWeatherProvider(
    private val providers: List<WeatherProvider>
) : WeatherProvider {

    init { require(providers.isNotEmpty()) }

    override fun sourcesFor(lat: Double, lon: Double): Set<WeatherSource> =
        providers.flatMapTo(linkedSetOf()) { it.sourcesFor(lat, lon) }

    override suspend fun getCurrentWeather(lat: Double, lon: Double): AppResult<WeatherSnapshot> =
        askAll { getCurrentWeather(lat, lon) }

    override suspend fun getForecastAt(
        lat: Double,
        lon: Double,
        targetEpochMs: Long
    ): AppResult<WeatherSnapshot> = askAll { getForecastAt(lat, lon, targetEpochMs) }

    private suspend fun askAll(
        call: suspend WeatherProvider.() -> AppResult<WeatherSnapshot>
    ): AppResult<WeatherSnapshot> = coroutineScope {
        val results = providers
            .map { async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { it.call() } ?: TIMED_OUT } }
            .awaitAll()
        val votes = results.mapNotNull { (it as? AppResult.Success)?.data }
        when (votes.size) {
            0    -> results.first()
            1    -> AppResult.Success(votes.single().run { copy(description = describe(votes, conditionType)) })
            else -> AppResult.Success(merge(votes))
        }
    }

    private fun merge(votes: List<WeatherSnapshot>): WeatherSnapshot {
        val type = votes.firstOrNull { it.conditionType != WeatherConditionType.CLEAR }?.conditionType
            ?: WeatherConditionType.CLEAR

        return WeatherSnapshot(
            conditionType = type,
            description   = describe(votes, type),
            tempCelsius   = votes.firstNotNullOfOrNull { it.tempCelsius },
            cityName      = votes.firstOrNull { it.cityName.isNotBlank() }?.cityName.orEmpty(),
            rainMmh       = if (type == WeatherConditionType.RAIN) votes.mapNotNull { it.rainMmh }.maxOrNull() else null,
            snowMmh       = if (type == WeatherConditionType.SNOW) votes.mapNotNull { it.snowMmh }.maxOrNull() else null,
            sources       = votes.flatMapTo(linkedSetOf()) { it.sources },
            votes         = votes
        )
    }

    private fun describe(votes: List<WeatherSnapshot>, type: WeatherConditionType): String {
        // 첫 공급자가 같은 판정을 냈으면 그 문장을 그대로 쓴다.
        val base = votes.first().takeIf { it.conditionType == type }?.description?.takeIf { it.isNotBlank() }
            ?: when (type) {
                WeatherConditionType.RAIN  -> "비가 내리고 있어요 ☔"
                WeatherConditionType.SNOW  -> "눈이 내리고 있어요 ❄️"
                WeatherConditionType.CLEAR -> "비, 눈 감지 없음"
            }
        // 의견이 갈렸을 때만 왜 앞당겼는지 알 수 있게 짧게 덧붙인다.
        val agree = votes.all { it.conditionType == type }
        return if (agree) base else "$base · 안전우선 반영"
    }

    companion object {
        /** NWS 는 한 번에 세 번 물어야 해서 평소 1~2초가 걸린다. 느린 통신까지 감안한 값. */
        const val PROVIDER_TIMEOUT_MS = 12_000L

        private val TIMED_OUT = AppResult.Error(TimeoutException(), "네트워크 연결을 확인해주세요")
    }
}

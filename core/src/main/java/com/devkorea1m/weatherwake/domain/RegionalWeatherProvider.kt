package com.devkorea1m.weatherwake.domain

import com.devkorea1m.weatherwake.data.repository.AppResult
import com.devkorea1m.weatherwake.geo.CountryBorders
import com.devkorea1m.weatherwake.geo.CountryFinder
import java.util.Locale

/**
 * 좌표 둘레에 있는 나라들의 기상 기관과 [global] 을 함께 보는 공급자.
 *
 * 국경 근처라 후보 나라가 둘이면 두 나라 기관을 모두 부른다. 맡을 기관이 없는 나라에서는
 * [global] 만 본다. 호출할 때마다 좌표로 다시 정하므로 여행 중에도 설정을 바꿀 필요가 없다.
 *
 * 나라를 늘리려면 [national] 에 한 줄을 더한다.
 *
 * @param national ISO 두 글자 나라 코드 → 그 나라 기상 기관
 */
class RegionalWeatherProvider(
    private val national: Map<String, WeatherProvider>,
    private val global: WeatherProvider,
    findCountries: () -> CountryFinder = { CountryBorders.bundled },
) : WeatherProvider {

    private val countries by lazy(findCountries)

    override fun sourcesFor(lat: Double, lon: Double): Set<WeatherSource> =
        providerFor(countries.countriesNear(lat, lon)).sourcesFor(lat, lon)

    override suspend fun getCurrentWeather(lat: Double, lon: Double): AppResult<WeatherSnapshot> =
        ask(lat, lon) { getCurrentWeather(lat, lon) }

    override suspend fun getForecastAt(
        lat: Double,
        lon: Double,
        targetEpochMs: Long
    ): AppResult<WeatherSnapshot> = ask(lat, lon) { getForecastAt(lat, lon, targetEpochMs) }

    private suspend fun ask(
        lat: Double,
        lon: Double,
        call: suspend WeatherProvider.() -> AppResult<WeatherSnapshot>
    ): AppResult<WeatherSnapshot> {
        val near = countries.countriesNear(lat, lon)
        return when (val result = providerFor(near).call()) {
            is AppResult.Success -> AppResult.Success(result.data.withLocalCityName(near.firstOrNull()))
            else -> result
        }
    }

    private fun providerFor(near: List<String>) =
        CrossValidatingWeatherProvider(near.mapNotNull { national[it] } + global)

    /**
     * 공급자가 준 지명 중 좌표가 놓인 나라의 것만 쓴다. 없으면 비운다.
     * OWM 은 백령도·연평도에 바다 건너 북한 도시 이름을 준다. 나라 이름만 온 것도 버린다.
     */
    private fun WeatherSnapshot.withLocalCityName(home: String?): WeatherSnapshot {
        val name = votes.ifEmpty { listOf(this) }.firstOrNull { vote ->
            vote.cityName.isNotBlank() &&
                (vote.cityCountry == null || (countries.sovereignOf(vote.cityCountry) == home &&
                    vote.cityName != Locale("", vote.cityCountry).getDisplayCountry(Locale.ENGLISH)))
        }?.cityName
        return copy(cityName = name.orEmpty())
    }
}

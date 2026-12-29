package com.devkorea1m.weatherwake.domain

import com.devkorea1m.weatherwake.data.model.WeatherConditionType

/**
 * Provider-독립 날씨 스냅샷.
 *
 * 강수량/적설량은 mm/h 실측값을 [rainMmh]/[snowMmh]에 직접 담는다.
 * null 은 "측정값 없음"을 의미하며 이 경우 소비자는 [conditionType]과
 * 민감도 임계값만으로 트리거 여부를 판단해야 한다 (API가 1h 필드를
 * 생략하는 이슬비/가벼운 눈 상황).
 *
 * [tempCelsius] 가 null 이면 기온 자료가 없는 것이다. 0 으로 채우지 않는다.
 *
 * [cityCountry] 는 공급자가 [cityName] 과 함께 알려 준 나라 코드. 지명을 쓸지 가리는 데만
 * 쓰고 화면에는 보이지 않는다.
 *
 * [sources] 는 이 스냅샷을 **실제로 구성한** 공급자 집합. 화면의 출처는 반드시 이 값으로
 * 적는다. NWS 가 실패해 OWM 값만 썼다면 {OWM} 이다.
 *
 * [votes] 는 여러 공급자를 합친 결과일 때 합치기 전의 답들. 하나뿐이면 비어 있다.
 */
data class WeatherSnapshot(
    val conditionType: WeatherConditionType,
    val description: String,
    val tempCelsius: Double?,
    val cityName: String,
    val rainMmh: Float? = null,
    val snowMmh: Float? = null,
    val sources: Set<WeatherSource> = emptySet(),
    val cityCountry: String? = null,
    val votes: List<WeatherSnapshot> = emptyList()
)

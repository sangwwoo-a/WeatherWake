package com.devkorea1m.weatherwake.domain

/**
 * 날씨 자료를 준 곳.
 *
 * 화면의 출처는 "물어보려던 곳" 이 아니라 실제로 답한 곳([WeatherSnapshot.sources])으로 적는다.
 * 기관이 실패해 OWM 값만 썼다면 {OWM} 이다.
 */
enum class WeatherSource {
    KMA,   // 기상청 국가기후데이터센터
    NWS,   // National Weather Service
    OWM    // OpenWeatherMap
}

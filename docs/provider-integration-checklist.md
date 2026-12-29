# 공급자 추가 체크리스트

새 기상 공급자(BOM, JMA, MetService 등)를 `WeatherProvider` 로 통합할 때
반드시 따라야 하는 절차와 원칙.

> **맥락**: 2026-04-24 Oita(-999℃) 사건 이후 정립. 라우팅 오판정·공급자 in-band
> sentinel·attribution 거짓 표기가 한 번에 터진 사례를 통해 배운 방어 패턴을
> 체크리스트화. 자세한 사건 경위는 CHANGELOG 1.2.4 / 1.2.5 참조.

---

## 원칙 (깨지 않을 것)

### 1. 공급자 어댑터의 책임: **원본 에러 표현을 AppResult.Error 로 번역**
- HTTP 200 이라도 payload 에 sentinel(-999, null, 빈 배열) 이 있으면 `AppResult.Error`
- "성공 응답 = 값 신뢰 가능" 이어야 함. 그 외는 모두 실패로 간주.
- 이 번역이 없으면 `CrossValidatingWeatherProvider` 의 OWM 폴백이 우회됨.

### 2. Attribution 의 진실의 원천: **WeatherSnapshot.sources**
- `sourcesFor()` 는 "물어볼 공급자" 일 뿐이다. 답이 온 뒤 화면의 출처는
  반드시 `weather.sources` 로 적는다.
- 공급자가 Success 를 반환할 때 자기 `WeatherSource` 라벨을 반드시 포함.
- `CrossValidatingWeatherProvider` 는 성공한 공급자 합집합 전파.

### 3. 나라는 점 하나로 정하지 않는다
- 앱은 대략적인 위치만 받는다. `CountryBorders` 가 좌표 둘레 5km 상자에 닿는 나라를 모두
  돌려주고, 상자에 나라가 없으면(바다) 30km 상자로 한 번 더 찾는다.
- 후보가 둘이면 두 나라 기관을 모두 부른다. 한 곳이라도 비·눈이면 앞당긴다.
- 국경 자료(country-coder)의 바다 쪽 경계는 거칠다. 틀려도 원칙 1·2 가 받쳐 준다.

### 4. 위치로 알아낸 나라 이름을 화면과 알림에 쓰지 않는다
- 기관 이름만 적는다. 분쟁 지역에서 나라 이름은 그 자체로 문제가 된다.

---

## 공급자별 상태

### ✅ 안전하게 추가 가능
- **KMA** (한국 기상청) — 이미 통합. 한반도 전역 커버.
- **NWS** (미 국립기상청) — 이미 통합. 미국 전역 커버.
- **OWM** (OpenWeatherMap) — 이미 통합. 전 세계 폴백.

- **CMC** (캐나다 기상 센터) — 코드는 갈래 `feat/offline-country-canada` 에 있고 아직 합치지 않았다. 알람 안정성 시험이 먼저다.

### 🟢 다음 추가 후보
- 그 갈래의 `:data-openmeteo` 를 합치면, Open-Meteo 에 있는 기관은 `WeatherWakeApp` 의 표에 한 줄을 더하면 된다.
  예) `"JP" to OpenMeteoWeatherProvider("jma_seamless", WeatherSource.JMA)`
- **BOM** (호주): 이웃 나라와 바다로 멀리 떨어져 있어 안전하다.
- **DWD (독일)**, **Met Office (영국)**, **Météo-France**: 국경 자료로 가릴 수 있다.

### 🟡 JMA (일본 기상청) — 넣기 전에 상우 님 결정이 필요
- 예전에는 네모 상자로 부산·대마도·독도를 나눌 수 없어 금지였다. 지금 자료로는
  독도 = KR, 부산 해운대 = KR 하나만, 대마도 = JP 하나만 나온다 (`CountryBordersTest`).
- 그래도 독도 날씨 출처가 일본 기관으로 표시되면 안 된다. 이 시험을 절대 빼지 않는다.

### 무료 조건
- Open-Meteo 무료 API 는 광고와 구독이 없는 비상업용 앱만, 하루 1만 번까지다.
  수익화를 하면 유료 요금제로 바꿔야 한다. 화면의 Open-Meteo 링크를 빼면 안 된다.

---

## 공급자 추가 체크리스트

1. [ ] **WeatherSource enum 에 항목 추가** (`core/.../domain/WeatherSource.kt`)
2. [ ] **국경 시험에 그 나라의 도시·섬·국경 도시를 추가** (`CountryBordersTest`)
3. [ ] **Provider 구현**
   - API 의 "no data" 표현 방식 문서화 (HTTP 404? 빈 배열? sentinel?)
   - 어댑터에서 모든 "no data" 표현을 `AppResult.Error` 로 번역
   - Success 반환 시 `sources = setOf(WeatherSource.XXX)` 포함
   - `getCurrentWeather` / `getForecastAt` 양쪽 동일 정책 적용
4. [ ] **`WeatherWakeApp` 의 `national` 표에 나라 코드와 공급자 추가**
5. [ ] **출처 표시 추가**: `weather_attribution_xx` (ko/en/default)와 `WeatherSourceText` 의 이름·링크.
   그 기관의 이용 조건이 요구하는 문구와 링크를 확인한다
6. [ ] **디버그 좌표 주입기에 경계 케이스 도시 추가**
   - 정상 케이스 + 이웃국 주요 도시 + 국경 도시
7. [ ] **해외 테스터 확보**
   - 해당 공급자 지역에 거주하는 테스터 1명 이상
   - 출시 전 Internal Testing 트랙 필수
8. [ ] **CHANGELOG 업데이트 + versionCode bump**

---

## 유지해야 할 테스트 좌표 (회귀 방지)

디버그 좌표 주입기(`DebugMenu`)와 `CountryBordersTest` 에 다음을 유지:

| 카테고리 | 도시 | 좌표 | 기대 sources |
|---|---|---|---|
| KR 정상 | Seoul | 37.57, 126.98 | {KMA, OWM} |
| KR 섬 | Dokdo | 37.24, 131.87 | {KMA, OWM} |
| US 정상 | San Francisco | 37.77, -122.42 | {NWS, OWM} |
| US 판핸들 | Juneau | 58.3, -134.42 | {NWS, OWM} |
| 큐슈 | Oita | 33.24, 131.61 | {OWM} |
| 캐나다 | Vancouver | 49.28, -123.12 | {OWM} |
| 유콘 | Whitehorse | 60.72, -135.05 | {OWM} |
| 멕시코 경계 | Monterrey | 25.67, -100.32 | {OWM} |
| 캐나다 | Toronto | 43.65, -79.38 | {OWM} |
| 멕시코 국경 | Tijuana | 32.51, -117.04 | {OWM} (NWS 404 폴백) |
| OWM 단독 | Hong Kong | 22.32, 114.17 | {OWM} |
| KR 앞바다 (기상청 실황 -999) | 해운대 앞바다 | 35.05, 129.25 | {OWM}, 예보는 {KMA, OWM} |
| KR 서해 5도 | 백령도 | 37.97, 124.72 | {KMA, OWM} |
| 대마도 | Tsushima | 34.20, 129.29 | {OWM} |
| 미국·캐나다 국경 | Detroit | 42.33, -83.05 | {NWS, OWM} |
| 미국·캐나다 국경 | Windsor | 42.31, -83.04 | {OWM} (NWS 404) |

새 공급자 추가 시 **이 목록은 절대 줄어들지 않아야** 한다 (회귀 방지).
새 공급자 커버리지에 해당하는 도시들을 추가만 할 것.

---

## 원칙 재확인

> **알람과 날씨는 신뢰도가 생명. 신뢰가 담보되지 못 하면 이 프로젝트는 안 하는 게 낫다.**

- 공급자 추가로 기능이 늘어나는 것보다, **잘못된 출처 표기로 신뢰가 깨지는 것**
  의 비용이 훨씬 크다.
- 의심스러운 케이스는 추가 보류. OWM 폴백으로 기능은 멀쩡하다.
- 특히 주권·영토 민감 지역은 `CountryBordersTest` 로 먼저 확인한다.

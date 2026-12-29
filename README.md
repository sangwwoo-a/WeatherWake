# WeatherWake

비나 눈이 예보된 날, 알람이 정해 둔 만큼 먼저 울리는 안드로이드 알람 앱입니다.

- Google Play: https://play.google.com/store/apps/details?id=com.devkorea1m.weatherwake
- 홈페이지: https://devkorea1m.com/weatherwake/
- 개인정보처리방침: https://devkorea1m.com/weatherwake/privacy-policy.html

## 동작 방식

1. 알람 시각 90분 전에 AlarmManager가 앱을 깨우고, WorkManager의 급한 작업(expedited work)이 그 시각의 날씨 예보를 한 번 조회합니다. 폰이 도즈 상태여도 제시간에 확인하기 위한 구조입니다.
2. 비나 눈이 예보되어 있으면 비와 눈 각각에 대해 정해 둔 만큼(15·30·45·60분, 기본값은 비 15분·눈 30분) 알람을 앞당겨 AlarmManager에 다시 등록합니다. 감지 민감도는 아주 민감·민감·보통·둔감 4단계입니다.
3. 예보가 맑음이면 알람을 그대로 두고, 이미 앞당겨진 상태에서 맑음으로 바뀌면 원래 시각으로 되돌립니다.
4. 확인한 결과를 소리 없는 알림으로 남깁니다. 앞당겼으면 몇 분 이동했는지와 이유를, 맑으면 원래 시각에 울린다는 것을 알려줍니다. 알람 화면과 알람 카드에도 나옵니다.
5. 날씨 조회가 실패하면 10분 간격으로 다시 시도하고, 그동안 알람은 처음 맞춘 시각에 그대로 울립니다.

날씨를 계속 감시하지 않고 90분 전에 한 번만 조회합니다. 조회에는 인터넷이 필요하지만 알람 자체는 오프라인에서도 울립니다.

## 날씨 데이터

좌표 둘레의 나라를 앱 안의 국경 자료로 찾아 맞는 공급자를 고릅니다. 나라 판별에는 네트워크를 쓰지 않습니다.

| 지역 | 함께 보는 공급자 |
|---|---|
| 한국 | 기상청 초단기실황·초단기예보 + OpenWeatherMap |
| 미국 | NWS 관측·시간별 예보 + OpenWeatherMap |
| 국경 근처 | 닿는 나라의 공급자 모두 + OpenWeatherMap |
| 그 외 | OpenWeatherMap |

한 곳이라도 앞당길 만한 비나 눈을 예보하면 앞당깁니다. 자료가 없거나 실패하거나 12초 안에 답이 없는 곳은 빼고 판단하며, 화면에 표시하는 출처는 실제로 응답한 공급자를 따릅니다. 한국 좌표는 기상청 5km 격자(nx, ny)로 변환해 요청합니다.

위치는 현재 위치(대략적 위치)를 쓰거나, 목록에서 직접 고를 수 있습니다. 목록에는 한국 시·군·구, 미국 주·도시, 영국·호주 주요 도시까지 394개 지역이 들어 있습니다.

## 프라이버시

- 계정과 로그인이 없습니다. 이름·이메일·전화번호를 받지 않습니다.
- 광고와 분석 SDK를 넣지 않았고, 인앱 결제도 없습니다.
- 위치 권한은 `ACCESS_COARSE_LOCATION` 하나만 요청합니다. 정밀 위치 권한은 요청하지 않습니다.
- 위치는 날씨 조회 요청에만 쓰고, 앱이 위치 이력을 따로 쌓지 않습니다. 사용자가 목록에서 고른 지역의 좌표만 기기에 저장됩니다.
- 날씨 조회 때 좌표가 해당 공급자(기상청, NWS, OpenWeatherMap)로 전송됩니다. 국경 근처에서는 두 나라 공급자에게 모두 전송됩니다. 그 외의 데이터를 외부로 보내지 않습니다.
- 알람과 설정은 기기 안 Room DB와 SharedPreferences에만 저장되고, 앱을 지우면 함께 삭제됩니다.

## 요구 사항

- Android 8.0(API 26) 이상, targetSdk 36
- 한국어·영어 UI

알람을 정시에 띄우기 위해 정확한 알람(`SCHEDULE_EXACT_ALARM`, `USE_EXACT_ALARM`), 전체 화면 인텐트, 알림 권한을 사용합니다. 첫 실행 때는 권한을 묻지 않고, 알람을 저장할 때 그 알람에 필요한 것만 묻습니다. 배터리 최적화 예외는 날씨를 확인하지 못한 채 알람이 울린 적이 있을 때만 안내합니다.

## 프로젝트 구조

| 모듈 | 역할 |
|---|---|
| `:app-kr` | 앱 진입점과 화면. 알람 설정·위치 설정·알람 링·알람음 선택 Activity, 알람 재생 Service, 리소스 |
| `:core` | 알람 스케줄링, 날씨 확인 Worker, Room DB, 위치, 공급자 라우팅과 교차 검증 |
| `:data-kma` | 기상청 초단기실황·초단기예보 Retrofit 클라이언트와 LCC 격자 변환 |
| `:data-nws` | NWS points·stations·forecastHourly 클라이언트 |
| `:data-owm` | OpenWeatherMap 현재 날씨·예보 클라이언트 |

`WeatherWakeRuntime`에 알람 리시버·메인 액티비티·날씨 공급자를 등록해 두고, `:core`의 스케줄러와 Worker가 이 레지스트리를 통해 앱 구현을 참조합니다. `RegionalWeatherProvider`가 좌표로 지역을 판정해 공급자를 고르므로, 여행 중에 좌표가 바뀌면 앱을 다시 시작하지 않아도 다음 조회부터 다른 공급자를 씁니다.

## 빌드

`local.properties`에 API 키 두 개가 필요합니다.

```properties
owm.api.key=YOUR_OPENWEATHERMAP_KEY
kma.service.key=YOUR_DATA_GO_KR_SERVICE_KEY
```

키가 비어 있으면 기상청 호출이 실패하고 OpenWeatherMap으로 폴백합니다.

```bash
./gradlew :app-kr:assembleDebug
```

디버그 빌드에서만 `local.properties`의 `weather.override=RAIN|SNOW|CLEAR`로 실제 날씨를 기다리지 않고 전체 흐름을 확인할 수 있습니다. 릴리스 빌드에는 적용되지 않습니다.

## 스택

Kotlin 2.2 · AGP 9.1.1 · Gradle 9.3.1 · Android Views + ViewBinding (Compose 미사용) · Room · WorkManager · Retrofit / OkHttp / Gson · Play Services Location · Coroutines

## 변경 이력

- `CHANGELOG.md` — 출시 노트
- `docs/CHANGELOG.md` — 버전별 상세 변경 사항

## 문의

sangwwoo84@gmail.com

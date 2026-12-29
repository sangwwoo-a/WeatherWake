package com.devkorea1m.weatherwake.worker

import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.domain.WeatherSnapshot
import com.devkorea1m.weatherwake.util.AlarmConstants

/** 날씨 확인 한 번의 결론. 이름이 그대로 저장되므로 바꾸면 이전 기록을 못 읽는다. */
enum class CheckOutcome {
    /** 비·눈 예보라 알람을 앞당겼다. */
    ADVANCED,
    /** 비·눈 예보가 없다. 원래 시각에 울린다. */
    CLEAR,
    /** 비·눈 예보는 있지만 사용자가 정한 민감도에 못 미친다. */
    BELOW_THRESHOLD,
    /** 비·눈 예보지만 사용자가 앞당김을 "없음" 으로 뒀다. */
    ADVANCE_OFF,
    /** 비·눈 예보지만 알람까지 남은 시간이 앞당길 분보다 짧다. */
    TOO_LATE,
    /** 이미 앞당겨 둔 알람이다. 할 일이 없다. */
    ALREADY_MOVED
}

/**
 * 날씨 확인의 판단만 모은 곳. 안드로이드 API 를 쓰지 않아 JVM 단위 테스트로 검증한다.
 */
object WeatherCheckRules {

    private const val MINUTE_MS = 60_000L

    /**
     * 확인 실패 시 다시 시도하는 간격.
     * 도즈 중에는 allow-while-idle 알람이 앱마다 9분에 한 번만 울리므로 그보다 길게 둔다.
     */
    const val RETRY_INTERVAL_MIN = 10L

    /** 재시도가 끝나고 앞당길 수 있도록 남겨 두는 여유. */
    private const val RETRY_MARGIN_MIN = 2L

    /**
     * 확인 알람 하나가 울릴 때 함께 확인할 알람의 범위.
     * 위와 같은 9분 제한 때문에, 7:00·7:05 처럼 붙은 알람은 첫 확인 때 같이 처리한다.
     */
    private const val BATCH_WINDOW_MIN = 9L

    /**
     * 비 민감도 → 임계 강수량 (mm/h) — 한국 우산 체감 기준
     * 0=아주민감(0.1) 1=민감(0.5) 2=보통(1.0) 3=둔감(3.0)
     */
    fun rainThreshold(sensitivity: Int): Float = when (sensitivity) {
        0    -> 0.1f
        1    -> 0.5f
        3    -> 3.0f
        else -> 1.0f   // 2=보통(기본)
    }

    /**
     * 눈 민감도 → 임계 적설량 (mm/h 기준, 1cm ≈ 1mm water equiv.)
     * 0=아주민감(0.5) 1=민감(1.0) 2=보통(3.0) 3=둔감(10.0)
     */
    fun snowThreshold(sensitivity: Int): Float = when (sensitivity) {
        0    -> 0.5f
        1    -> 1.0f
        3    -> 10.0f
        else -> 3.0f   // 2=보통(기본)
    }

    /** 이 날씨에 적용할 앞당김 분. 맑으면 0. */
    fun advanceMinutes(type: WeatherConditionType, alarm: AlarmEntity): Int = when (type) {
        WeatherConditionType.RAIN  -> alarm.rainAdvanceMin
        WeatherConditionType.SNOW  -> alarm.snowAdvanceMin
        WeatherConditionType.CLEAR -> 0
    }

    /**
     * 예보를 보고 알람을 어떻게 할지 정한다.
     *
     * mm/h 수치가 있고 > 0 이면 임계값과 비교한다 — "드리즐·혼합강수 같은 소량 강수는
     * 민감도에 따라 거른다" 정책. 그게 아니면 (수치 null, 또는 실측 0 인데 공급자가
     * 강수 코드를 단언하는 경우) 민감도 "보통(2)" 이하일 때 conditionType 만으로도 앞당긴다.
     * "둔감(3)" 은 폭우만 원한다는 뜻이므로 수치가 있어야 한다.
     *
     * KMA 혼합강수(PTY 2/6)와 OWM 이슬비(3xx) 처럼 "비가 오지만 mm/h 를 작게 보고" 하는
     * 경우에 보통 민감도 사용자가 앞당김을 놓치던 문제(v1.7 이전) 때문에 이렇게 한다.
     *
     * @param diffMin 원래 알람 시각까지 남은 분
     */
    fun decide(
        type: WeatherConditionType,
        rainMmh: Float?,
        snowMmh: Float?,
        alarm: AlarmEntity,
        diffMin: Long
    ): CheckOutcome {
        if (type == WeatherConditionType.CLEAR) return CheckOutcome.CLEAR
        if (alarm.isMoved) return CheckOutcome.ALREADY_MOVED

        val isRain      = type == WeatherConditionType.RAIN
        val amount      = if (isRain) rainMmh else snowMmh
        val sensitivity = if (isRain) alarm.rainSensitivity else alarm.snowSensitivity
        val threshold   = if (isRain) rainThreshold(sensitivity) else snowThreshold(sensitivity)
        val triggered   = if (amount != null && amount > 0f) amount >= threshold
                          else sensitivity <= 2
        val advance     = advanceMinutes(type, alarm)

        return when {
            !triggered          -> CheckOutcome.BELOW_THRESHOLD
            advance <= 0        -> CheckOutcome.ADVANCE_OFF
            diffMin <= advance  -> CheckOutcome.TOO_LATE
            else                -> CheckOutcome.ADVANCED
        }
    }

    /**
     * 여러 기관의 답을 하나씩 보고, 한 곳이라도 앞당길 비·눈이면 앞당긴다.
     *
     * 합친 값 하나로만 정하면 놓친다. 예) 한 곳은 약한 비, 다른 곳은 큰 눈이면 합친 값은
     * "약한 비" 가 되어 민감도에 못 미친다. 여러 곳이면 가장 많이 앞당기는 쪽을 따른다.
     *
     * @return 앞당김의 이유가 된 날씨와 결론
     */
    fun decide(
        weather: WeatherSnapshot,
        alarm: AlarmEntity,
        diffMin: Long
    ): Pair<WeatherConditionType, CheckOutcome> {
        fun WeatherSnapshot.outcome() = decide(conditionType, rainMmh, snowMmh, alarm, diffMin)
        return weather.votes
            .map { it.conditionType to it.outcome() }
            .filter { (_, outcome) -> outcome == CheckOutcome.ADVANCED }
            .maxByOrNull { (type, _) -> advanceMinutes(type, alarm) }
            ?: (weather.conditionType to weather.outcome())
    }

    /**
     * 확인에 실패했을 때 다음 시도 시각. 그때 성공해도 앞당길 시간이 없으면 null.
     */
    fun nextRetryMs(nowMs: Long, alarmMs: Long, alarm: AlarmEntity): Long? {
        // 비·눈 중 더 짧은 앞당김이라도 살릴 수 있을 때까지는 다시 시도한다.
        val shortestAdvance = listOf(alarm.rainAdvanceMin, alarm.snowAdvanceMin)
            .filter { it > 0 }
            .minOrNull() ?: AlarmConstants.DEFAULT_RAIN_ADVANCE_MIN
        val next     = nowMs + RETRY_INTERVAL_MIN * MINUTE_MS
        val deadline = alarmMs - (shortestAdvance + RETRY_MARGIN_MIN) * MINUTE_MS
        return next.takeIf { it <= deadline }
    }

    /** 확인 알람이 울린 지금, 이 알람도 같이 확인할 차례인지. */
    fun isDue(nowMs: Long, alarmMs: Long, alreadyChecked: Boolean): Boolean {
        if (alreadyChecked) return false
        val untilMs = alarmMs - nowMs
        return untilMs > 0 &&
            untilMs <= (AlarmConstants.WEATHER_CHECK_BEFORE_MIN + BATCH_WINDOW_MIN) * MINUTE_MS
    }

    /**
     * [recordAlarmMs] 를 두고 한 확인이 지금 울리는 알람의 것인지.
     * 앞당겨 울리면 원래 시각이 최대 1시간 뒤이고, "5분 더" 를 몇 번 누르면 조금 지나 있다.
     */
    fun belongsToRing(recordAlarmMs: Long, nowMs: Long): Boolean =
        recordAlarmMs - nowMs in -(60 * MINUTE_MS)..(90 * MINUTE_MS)
}

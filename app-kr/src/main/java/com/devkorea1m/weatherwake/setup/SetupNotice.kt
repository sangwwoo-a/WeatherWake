package com.devkorea1m.weatherwake.setup

/**
 * 메인 화면 위쪽에 하나씩 보여 주는 "이 설정이 빠져 있어요" 안내.
 *
 * 예전에는 첫 실행에서 권한 다섯 개를 연달아 물었다. 지금은 첫 실행에서 아무것도 묻지 않고,
 * 켜 둔 알람에 실제로 영향이 있는 것만 가장 중요한 것부터 하나 보여 준다.
 */
enum class SetupNotice {
    /** 알림이 꺼져 있으면 소리는 나도 끄기 버튼이 저절로 뜨지 않아 앱을 열어야 끌 수 있다. */
    NOTIFICATION,
    /** 정확한 알람 권한이 없으면 알람 등록 자체가 거부된다 (Android 12). */
    EXACT_ALARM,
    /** 날씨를 볼 지역이 없으면 비·눈이 와도 앞당기지 못한다. */
    LOCATION,
    /** 전체 화면 알림이 꺼져 있으면 잠금 화면에 큰 알람 화면 대신 알림만 뜬다. */
    FULL_SCREEN,
    /** 최근 알람이 날씨 확인 없이 울렸다. 절전 예외가 도움이 될 수 있다. */
    BATTERY;

    companion object {

        /** "나중에" 를 누른 안내를 다시 보여 주기까지의 기간. */
        const val SNOOZE_MS = 7L * 24 * 60 * 60 * 1000

        /**
         * @param snoozedUntilMs 안내별로 "나중에" 가 끝나는 시각. 누른 적 없으면 0
         * @return 지금 보여 줄 안내. 없으면 null
         */
        fun pick(state: SetupState, nowMs: Long, snoozedUntilMs: (SetupNotice) -> Long): SetupNotice? {
            // 켜 둔 알람이 없으면 아직 필요한 권한도 없다.
            if (!state.hasEnabledAlarm) return null
            return entries.firstOrNull { it.isNeeded(state) && snoozedUntilMs(it) <= nowMs }
        }
    }

    private fun isNeeded(s: SetupState): Boolean = when (this) {
        NOTIFICATION -> !s.notificationsOn
        EXACT_ALARM  -> !s.exactAlarmAllowed
        LOCATION     -> s.hasWeatherAlarm && !s.hasSavedLocation
        FULL_SCREEN  -> !s.fullScreenAllowed
        BATTERY      -> s.hasWeatherAlarm && s.missedLastCheck && !s.batteryExempt
    }
}

/** 안내를 고르는 데 필요한 현재 상태. */
data class SetupState(
    val hasEnabledAlarm: Boolean,
    val hasWeatherAlarm: Boolean,
    val notificationsOn: Boolean,
    val exactAlarmAllowed: Boolean,
    val hasSavedLocation: Boolean,
    val fullScreenAllowed: Boolean,
    val batteryExempt: Boolean,
    val missedLastCheck: Boolean
)

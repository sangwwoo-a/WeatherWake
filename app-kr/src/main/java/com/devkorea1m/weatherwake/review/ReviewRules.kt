package com.devkorea1m.weatherwake.review

/**
 * 리뷰를 물어볼 때가 됐는지에 대한 판단. JVM 단위 테스트로 검증한다.
 *
 * 아래 둘 중 하나를 겪었고
 *  - 날씨 때문에 앞당겨진 알람이 [MIN_BOOSTED_WAKES] 번 이상 울렸거나
 *  - 서로 다른 [MIN_WAKE_DAYS] 일에 이 앱의 알람으로 일어났고
 * 앱을 [MIN_USE_DAYS] 일 이상 열었고, 마지막 요청에서 [COOLDOWN_DAYS] 일이 지났을 때.
 *
 * 앞당겨진 알람만 조건으로 두면 비·눈이 드문 겨울에는 매일 잘 쓰는 사람도 요청을 못 받는다.
 */
object ReviewRules {

    /** 앞당겨진 알람 한 번이면 충분하다. 그날 아침이 앱이 제값을 한 순간이다. */
    const val MIN_BOOSTED_WAKES = 1

    /** 평일 알람 한 주. 알람이 믿을 만한지 판단할 수 있을 만큼 써 본 시점이다. */
    const val MIN_WAKE_DAYS = 5

    /** 설치 당일에 물어보는 일이 없도록. */
    const val MIN_USE_DAYS = 2

    const val COOLDOWN_DAYS = 90L
    private const val COOLDOWN_MS = COOLDOWN_DAYS * 24 * 60 * 60 * 1000

    fun isDue(
        boostedWakes: Int,
        wakeDays: Int,
        useDays: Int,
        lastRequestAtMs: Long,
        nowMs: Long
    ): Boolean {
        val experienced = boostedWakes >= MIN_BOOSTED_WAKES || wakeDays >= MIN_WAKE_DAYS
        if (!experienced || useDays < MIN_USE_DAYS) return false
        return nowMs - lastRequestAtMs >= COOLDOWN_MS
    }
}

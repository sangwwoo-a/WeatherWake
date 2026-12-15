package com.devkorea1m.weatherwake.review

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.play.core.review.ReviewManagerFactory
import kotlinx.coroutines.tasks.await
import java.time.LocalDate

/**
 * Google Play 스토어 리뷰 요청.
 *
 * 다이얼로그는 Play 가 직접 그리므로 앱 안에 별도 화면이나 문구가 없다. 이 클래스가
 * 정하는 건 "언제 한 번 물어볼지" 뿐이다. Play 쪽에도 앱당 할당량이 있지만 그 할당량은
 * 앱에 알려주지 않기 때문에, 여기서 따로 세어 과하게 묻지 않도록 한다.
 *
 * 요청 조건
 *  - 날씨 때문에 앞당겨져 울린 알람이 [MIN_BOOSTED_WAKES] 번 이상 있었고
 *  - 앱을 [MIN_USE_DAYS] 일 이상 서로 다른 날에 열었고
 *  - 마지막 요청에서 [COOLDOWN_DAYS] 일이 지났을 때
 */
class InAppReviewPrompt(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 앱을 연 날 수. 하루에 여러 번 열어도 한 번만 센다. */
    fun recordAppOpen() {
        val today = LocalDate.now().toEpochDay()
        if (prefs.getLong(KEY_LAST_OPEN_DAY, NOT_SET) == today) return
        prefs.edit()
            .putLong(KEY_LAST_OPEN_DAY, today)
            .putInt(KEY_USE_DAYS, prefs.getInt(KEY_USE_DAYS, 0) + 1)
            .apply()
    }

    /** 날씨로 앞당겨진 알람이 울렸을 때. AlarmService 가 호출한다. */
    fun recordBoostedWake() {
        prefs.edit()
            .putInt(KEY_BOOSTED_WAKES, prefs.getInt(KEY_BOOSTED_WAKES, 0) + 1)
            .apply()
    }

    fun isDue(): Boolean {
        if (prefs.getInt(KEY_BOOSTED_WAKES, 0) < MIN_BOOSTED_WAKES) return false
        if (prefs.getInt(KEY_USE_DAYS, 0) < MIN_USE_DAYS) return false
        return System.currentTimeMillis() - prefs.getLong(KEY_LAST_REQUEST_AT, 0L) >= COOLDOWN_MS
    }

    /**
     * 조건이 맞으면 리뷰 흐름을 띄운다. 화면이 살아 있는 상태에서만 호출할 것.
     *
     * 남은 할당량이 없으면 다이얼로그 없이 조용히 끝나고, 그 사실은 앱이 알 수 없다
     * (API 가 결과를 주지 않는다). 그래서 요청을 보낸 시점을 먼저 기록해 두고 쿨다운을 건다.
     */
    suspend fun requestIfDue(activity: Activity) {
        if (!isDue()) return
        prefs.edit().putLong(KEY_LAST_REQUEST_AT, System.currentTimeMillis()).apply()
        runCatching {
            val manager = ReviewManagerFactory.create(activity)
            val reviewInfo = manager.requestReviewFlow().await()
            manager.launchReviewFlow(activity, reviewInfo).await()
        }.onFailure {
            Log.w(TAG, "review flow unavailable: ${it.javaClass.simpleName} ${it.message}")
        }
    }

    private companion object {
        const val TAG = "InAppReviewPrompt"
        const val PREFS_NAME = "in_app_review"
        const val KEY_BOOSTED_WAKES = "boosted_wakes"
        const val KEY_USE_DAYS = "use_days"
        const val KEY_LAST_OPEN_DAY = "last_open_day"
        const val KEY_LAST_REQUEST_AT = "last_request_at"
        const val NOT_SET = Long.MIN_VALUE

        /** 앞당겨진 알람 한 번이면 충분하다. 그날 아침이 앱이 제값을 한 순간이다. */
        const val MIN_BOOSTED_WAKES = 1

        /** 설치 당일 권한 안내만 보고 물어보는 일이 없도록. */
        const val MIN_USE_DAYS = 2

        const val COOLDOWN_DAYS = 90L
        const val COOLDOWN_MS = COOLDOWN_DAYS * 24 * 60 * 60 * 1000
    }
}

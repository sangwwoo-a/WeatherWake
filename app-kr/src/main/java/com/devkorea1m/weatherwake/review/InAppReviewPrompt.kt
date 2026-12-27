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
 * 언제 물을지는 [ReviewRules] 가 정한다.
 *
 * Play 가이드라인(developer.android.com/guide/playcore/in-app-review): 앱을 충분히 써 본 뒤에
 * 요청하고, 과하게 요청하지 않고, 요청 전에 "마음에 드세요?" 같은 질문을 하지 않는다.
 * 그래서 이 클래스 앞뒤로 어떤 안내 문구나 버튼도 두지 않는다.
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

    /** 알람을 듣고 "끄기" 로 끝낸 날. 하루에 알람이 여러 개여도 한 번만 센다. */
    fun recordWakeDay() {
        val today = LocalDate.now().toEpochDay()
        if (prefs.getLong(KEY_LAST_WAKE_DAY, NOT_SET) == today) return
        prefs.edit()
            .putLong(KEY_LAST_WAKE_DAY, today)
            .putInt(KEY_WAKE_DAYS, prefs.getInt(KEY_WAKE_DAYS, 0) + 1)
            .apply()
    }

    fun isDue(): Boolean = ReviewRules.isDue(
        boostedWakes    = prefs.getInt(KEY_BOOSTED_WAKES, 0),
        wakeDays        = prefs.getInt(KEY_WAKE_DAYS, 0),
        useDays         = prefs.getInt(KEY_USE_DAYS, 0),
        lastRequestAtMs = prefs.getLong(KEY_LAST_REQUEST_AT, 0L),
        nowMs           = System.currentTimeMillis()
    )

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
        const val KEY_WAKE_DAYS = "wake_days"
        const val KEY_LAST_WAKE_DAY = "last_wake_day"
        const val KEY_USE_DAYS = "use_days"
        const val KEY_LAST_OPEN_DAY = "last_open_day"
        const val KEY_LAST_REQUEST_AT = "last_request_at"
        const val NOT_SET = Long.MIN_VALUE
    }
}

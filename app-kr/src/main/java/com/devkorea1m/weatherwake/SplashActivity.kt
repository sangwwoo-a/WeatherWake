package com.devkorea1m.weatherwake

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.TextView
import androidx.activity.addCallback

/**
 * 앱 최초 진입 시 2초간 "DevKorea1m" 브랜드 마크를 보여주는 시작 화면.
 *
 * - 종이 바탕에 "DevKorea" 는 앱의 글자색, "1m" 은 brand_accent 색 (밝은 종이에서 YouTube Red).
 * - [AUTO_DISMISS_MS] 뒤에 [MainActivity] 로 넘어가며 finish() 하므로 뒤로가기로 돌아오지 않는다.
 * - Android 12+ 가 먼저 띄우는 시스템 시작 화면(앱 아이콘)도 같은 종이색이라 자연스럽게 이어진다.
 *
 * 누를 것이 없다. 브랜드 링크는 MainActivity 의 워터마크에서 제공한다.
 */
class SplashActivity : PaperActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enablePaperEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        PaperStyle.saved(this).applySplash(this)

        // 뒤로가기 무시 — 2초 동안 브랜드 마크를 보여 준다.
        onBackPressedDispatcher.addCallback(this) { }

        renderBrandMark()

        // 지정 시간 후 MainActivity 로 전환.
        // Handler 는 main looper 기준으로 안전하게 delay 예약.
        Handler(Looper.getMainLooper()).postDelayed({
            // 알람이 울리는 중이라 RingScreenOpener 가 알람 화면으로 넘긴 경우.
            if (isFinishing || isDestroyed) return@postDelayed
            startActivity(Intent(this, MainActivity::class.java))
            // finishAfterTransition 은 Android 기본 activity 전환 애니메이션을 활용해
            // Splash → MainActivity 페이드가 부드럽게 이어지도록 한다.
            finish()
        }, AUTO_DISMISS_MS)
    }

    private fun renderBrandMark() {
        val brand = SpannableStringBuilder(getString(R.string.brand_name_prefix))   // "DevKorea"
        val accentStart = brand.length
        brand.append(getString(R.string.brand_name_accent))                         // "1m"
        brand.setSpan(ForegroundColorSpan(getColor(R.color.brand_accent)), accentStart, brand.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        findViewById<TextView>(R.id.tvSplashBrand).text = brand
    }

    companion object {
        private const val AUTO_DISMISS_MS = 2000L
    }
}

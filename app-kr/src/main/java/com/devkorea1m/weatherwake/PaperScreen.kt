package com.devkorea1m.weatherwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.util.AttributeSet
import android.view.View
import androidx.activity.ComponentActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 화면을 시스템 바 뒤까지 넓히고 바 아이콘을 종이색에 맞춘다. 기기의 어두운 모드가 아니라
 * 앱에서 고른 색상을 따른다. super.onCreate 앞에서 부른다.
 *
 * androidx 의 enableEdgeToEdge() 는 안드로이드 15에서 지원 중단된 명령(setStatusBarColor 등)을
 * 품고 있어 쓰지 않는다. 안드로이드 15부터는 시스템이 화면을 넓히고, 그 앞 버전의 투명한 바와
 * 카메라 구멍 처리는 테마(themes.xml)가 맡는다.
 */
fun ComponentActivity.enablePaperEdgeToEdge() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
    }
    val light = !resources.getBoolean(R.bool.dark)
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = light
        isAppearanceLightNavigationBars = light
    }
}

/** 카드와 알람 화면의 시각 표기. 기기 설정과 상관없이 12시간제로 통일한다. */
object ClockText {

    /** "7:20". 숫자 글꼴에 있는 숫자만 쓴다. */
    fun time(ms: Long): String = SimpleDateFormat("h:mm", Locale.US).format(Date(ms))

    /** "오전" / "AM". 최신 안드로이드는 한국어에서도 시스템 표기가 "AM" 이라 직접 정한다. */
    fun amPm(context: Context, ms: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = ms }
        return context.getString(if (calendar.get(Calendar.AM_PM) == Calendar.AM) R.string.time_am else R.string.time_pm)
    }

    /** "오전 7:20" */
    fun full(context: Context, ms: Long): String = context.getString(R.string.time_full, amPm(context, ms), time(ms))

    /** 표기용으로 만든 [hour]시 [minute]분. 날짜는 뜻이 없다. */
    fun at(hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        set(2000, Calendar.JANUARY, 1, hour, minute, 0)   // 서머타임으로 없는 시각이 생기지 않는 날
    }.timeInMillis
}

/** 글자 아래에 밑줄을 긋는 글자 버튼. */
class UnderlineButton @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    AppCompatTextView(context, attrs) {

    private val density = resources.displayMetrics.density
    private val line = PaperLine(context, R.color.line, 2f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val y = baseline + 6 * density
        line.draw(canvas, paddingLeft.toFloat(), y, (width - paddingRight).toFloat(), y)
    }

    /** 화면 읽기가 버튼이라고 알려 주게 한다. */
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
}

/**
 * 시스템 바와 카메라 구멍만큼 안쪽으로 들인다.
 *
 * @param withKeyboard 글자를 쓰는 화면. 자판이 올라오면 그 위로 줄어든다.
 */
fun View.padForSystemBars(withKeyboard: Boolean = false) {
    var types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    if (withKeyboard) types = types or WindowInsetsCompat.Type.ime()
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(types)
        view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        insets
    }
}

/** 글 가운데 일부에만 [typeface] 를 쓴다. (TypefaceSpan 은 안드로이드 9부터 글꼴 파일을 받는다) */
class FontSpan(private val typeface: Typeface?) : MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) { paint.typeface = typeface }
    override fun updateDrawState(paint: TextPaint) { paint.typeface = typeface }
}

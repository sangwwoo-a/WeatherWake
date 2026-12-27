package com.devkorea1m.weatherwake

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** 12시간제 바퀴의 셈. 시 바퀴는 0번 칸이 12시, 1번 칸이 1시다. */
object WheelTime {
    fun hour24(hourRow: Int, pm: Boolean): Int = hourRow + if (pm) 12 else 0

    /** 11시와 12시 사이를 지나면 오전/오후가 바뀐다. */
    fun crossesNoon(from: Int, to: Int): Boolean = (from == 11 && to == 0) || (from == 0 && to == 11)

    /** 59분 → 0분이면 다음 시(+1), 0분 → 59분이면 앞 시(-1), 아니면 0. */
    fun hourCarry(fromMinute: Int, toMinute: Int): Int = when {
        fromMinute == 59 && toMinute == 0 -> 1
        fromMinute == 0 && toMinute == 59 -> -1
        else -> 0
    }
}

/** 오전/오후, 시, 분 바퀴 세 개. 기기 설정과 상관없이 12시간제다. */
class TimeWheel @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {

    private val amPmWheel = WheelView(context, listOf(context.getString(R.string.time_am), context.getString(R.string.time_pm)),
        wraps = false, isNumber = false) { it }
    private val hourWheel = WheelView(context, listOf("12") + (1..11).map { it.toString() },
        wraps = true, isNumber = true) { context.getString(R.string.wheel_hour, it) }
    private val minuteWheel = WheelView(context, (0..59).map { "%02d".format(java.util.Locale.US, it) },
        wraps = true, isNumber = true) { context.getString(R.string.wheel_minute, it) }

    init {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_HORIZONTAL
        // 오전/오후를 시각 앞에 쓰는 언어(한국어)와 뒤에 쓰는 언어(영어)
        val amPmFirst = context.getString(R.string.time_full, "a", "t").startsWith("a")
        val wheels = if (amPmFirst) listOf(amPmWheel, hourWheel, minuteWheel) else listOf(hourWheel, minuteWheel, amPmWheel)
        wheels.forEachIndexed { i, wheel ->
            addView(wheel, LayoutParams(0, LayoutParams.WRAP_CONTENT, if (wheel === amPmWheel) 76f else 92f).apply {
                if (i > 0) marginStart = sp(14f).roundToInt()
            })
        }
        amPmWheel.onStep = { _, _ -> onChange?.invoke() }
        hourWheel.onStep = { from, to ->
            if (WheelTime.crossesNoon(from, to)) amPmWheel.animateTo(1 - amPmWheel.target)
            onChange?.invoke()
        }
        minuteWheel.onStep = { from, to ->
            val carry = WheelTime.hourCarry(from, to)
            if (carry != 0) hourWheel.stepBy(carry)
            onChange?.invoke()
        }
    }

    /** 바퀴가 한 칸이라도 움직일 때마다. 여기서는 구르는 바퀴를 멈추지 않는 [targetHour], [targetMinute] 를 읽는다. */
    var onChange: (() -> Unit)? = null

    val targetHour: Int get() = WheelTime.hour24(hourWheel.target, pm = amPmWheel.target == 1)
    val targetMinute: Int get() = minuteWheel.target

    var hour: Int
        get() {
            settle()
            return WheelTime.hour24(hourWheel.value, pm = amPmWheel.value == 1)
        }
        set(value) {
            hourWheel.value = value % 12
            amPmWheel.value = value / 12
        }

    var minute: Int
        get() {
            settle()
            return minuteWheel.value
        }
        set(value) { minuteWheel.value = value }

    init {
        val now = Calendar.getInstance()
        hour = now.get(Calendar.HOUR_OF_DAY)
        minute = now.get(Calendar.MINUTE)
    }

    /** 아직 구르고 있으면 멈출 자리로 바로 보낸다. 분이 시를, 시가 오전/오후를 움직이므로 이 순서다. */
    private fun settle() {
        minuteWheel.settle()
        hourWheel.settle()
        amPmWheel.settle()
    }

    private fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 넓은 화면에서 바퀴가 벌어지지 않게 가운데에 모은다.
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val side = ((width - sp(288f)) / 2).coerceAtLeast(0f).roundToInt()
        setPadding(side, 0, side, 0)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSaveInstanceState(): Parcelable = Bundle().apply {
        putParcelable("super", super.onSaveInstanceState())
        putInt("hour", hour)
        putInt("minute", minute)
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        val bundle = state as? Bundle ?: return super.onRestoreInstanceState(state)
        @Suppress("DEPRECATION")
        super.onRestoreInstanceState(bundle.getParcelable("super"))
        hour = bundle.getInt("hour")
        minute = bundle.getInt("minute")
    }
}

/** 위아래로 굴려 고르는 바퀴 하나. 가운데 값이 크고, 위아래 이웃 값은 작고 흐리다. */
class WheelView(
    context: Context,
    private val labels: List<String>,
    private val wraps: Boolean,
    isNumber: Boolean,
    private val describe: (String) -> String,
) : View(context) {

    /** 한 칸 움직일 때마다 (이전 칸, 새 칸). [value] 로 직접 정할 때는 부르지 않는다. */
    var onStep: ((from: Int, to: Int) -> Unit)? = null

    var value: Int
        get() = Math.floorMod(row, labels.size)
        set(index) {
            animator?.cancel()
            position = index.toFloat()
            row = index
            announce()
            invalidate()
        }

    private var row = 0            // 가운데에 있는 칸. 이어지는 바퀴에서는 끝없이 커지거나 작아진다.
    private var position = 0f      // 그리는 자리
    private var animator: ValueAnimator? = null

    private fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val rowGap = sp(56f)
    private val halfCenter = sp(33f)
    private val bigSize = sp(if (isNumber) 42f else 22f)
    private val smallSize = sp(if (isNumber) 25f else 18f)
    private val bigFont = font(if (isNumber) R.font.text_heavy else R.font.text_heavy)
    private val smallFont = font(if (isNumber) R.font.text_bold else R.font.text_regular)
    private val ink = context.getColor(R.color.ink)
    private val inkSub = context.getColor(R.color.ink_sub)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        drawWithPencil(resources)
    }
    private val line = PaperLine(context, R.color.line, 2f)

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var velocity: VelocityTracker? = null
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false

    init {
        isFocusable = true
        announce()
    }

    private fun font(id: Int): Typeface = ResourcesCompat.getFont(context, id) ?: Typeface.DEFAULT_BOLD

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(
        getDefaultSize(sp(92f).roundToInt(), widthMeasureSpec),
        resolveSize((2 * halfCenter + 2 * sp(50f)).roundToInt(), heightMeasureSpec),
    )

    override fun onDraw(canvas: Canvas) {
        val middle = height / 2f
        line.draw(canvas, 0f, middle - halfCenter, width.toFloat(), middle - halfCenter)
        line.draw(canvas, 0f, middle + halfCenter, width.toFloat(), middle + halfCenter)
        val nearest = position.roundToInt()
        for (i in nearest - 2..nearest + 2) {
            if (!wraps && i !in labels.indices) continue
            val offset = i - position
            val far = min(abs(offset), 1f)
            text.textSize = bigSize + (smallSize - bigSize) * far
            text.typeface = if (far < 0.5f) bigFont else smallFont
            text.color = ColorUtils.blendARGB(ink, inkSub, far)
            val y = middle + offset * rowGap - (text.ascent() + text.descent()) / 2
            canvas.drawText(labels[Math.floorMod(i, labels.size)], width / 2f, y, text)
        }
    }

    // ─── 움직이기 ───────────────────────────────────────────────

    private fun moveTo(newPosition: Float) {
        position = if (wraps) newPosition else newPosition.coerceIn(0f, labels.lastIndex.toFloat())
        val target = position.roundToInt()
        while (row != target) {
            val from = value
            row += if (target > row) 1 else -1
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onStep?.invoke(from, value)
        }
        invalidate()
    }

    /** 멈춰 있거나 구르는 중이거나, 지금 목표에서 [count] 칸 더 간다. */
    fun stepBy(count: Int) = rollTo((animatorTarget ?: row) + count)

    fun animateTo(index: Int) = rollTo((animatorTarget ?: row) + (index - target))

    /** 구르는 중이면 멈출 자리의 값, 아니면 지금 값 */
    val target: Int get() = Math.floorMod(animatorTarget ?: row, labels.size)

    private var animatorTarget: Int? = null

    private fun rollTo(targetRow: Int) {
        animator?.cancel()
        val target = if (wraps) targetRow else targetRow.coerceIn(labels.indices)
        val distance = abs(target - position)
        animatorTarget = target
        val roll = ValueAnimator.ofFloat(position, target.toFloat()).apply {
            duration = (180 + 60 * distance).toLong().coerceAtMost(900)
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { moveTo(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    animatorTarget = null
                    animator = null
                    announce()
                    sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
                }
            })
        }
        animator = roll
        roll.start()   // 애니메이션을 끈 기기에서는 여기서 바로 끝난다
    }

    fun settle() {
        animator?.end()
        if (position != row.toFloat()) moveTo(row.toFloat())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val tracker = velocity ?: VelocityTracker.obtain().also { velocity = it }
        tracker.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)   // 바깥 화면이 같이 움직이지 않게
                dragging = animator != null                       // 구르는 중에 누르면 거기서 잡는다
                animator?.cancel()
                downY = event.y
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(event.y - downY) > touchSlop) {
                    dragging = true
                    lastY = event.y
                }
                if (dragging) {
                    moveTo(position - (event.y - lastY) / rowGap)
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    tracker.computeCurrentVelocity(1000)
                    val coast = (-tracker.yVelocity / rowGap * 0.2f).coerceIn(-24f, 24f)
                    rollTo((position + coast).roundToInt())
                } else {
                    performClick()
                    val tapped = ((event.y - height / 2f) / rowGap).roundToInt()
                    if (tapped != 0) rollTo(row + tapped)
                }
                endTouch()
            }
            MotionEvent.ACTION_CANCEL -> {
                rollTo(position.roundToInt())
                endTouch()
            }
        }
        return true
    }

    private fun endTouch() {
        velocity?.recycle()
        velocity = null
        dragging = false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> stepBy(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> stepBy(1)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        settle()
    }

    // ─── 화면 읽기 ──────────────────────────────────────────────

    private fun announce() {
        contentDescription = describe(labels[value])
    }

    /** 화면 읽기에서 위아래로 쓸어 값을 바꿀 수 있는 조절 막대로 알린다. */
    override fun getAccessibilityClassName(): CharSequence = "android.widget.SeekBar"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (wraps || value < labels.lastIndex) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (wraps || value > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> stepBy(1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> stepBy(-1)
            else -> return super.performAccessibilityAction(action, arguments)
        }
        return true
    }
}

package com.devkorea1m.weatherwake

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.graphics.PathParser
import com.google.android.material.theme.MaterialComponentsViewInflater
import org.xmlpull.v1.XmlPullParser
import kotlin.math.max
import kotlin.math.sin

/** 연필 선: 반듯한 길을 손으로 그은 것처럼 조금 흔들고, 흑연 결을 입혀 두 번 긋는다. */
object Pencil {

    fun isOn(resources: Resources): Boolean = resources.getBoolean(R.bool.pencil)

    /** 흑연 결이 있는 붓. [tile] 의 색은 무시하고 [color] 로 칠한다. */
    fun paint(resources: Resources, @DrawableRes tile: Int, color: Int? = null) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val options = BitmapFactory.Options().apply { inScaled = false }
        shader = BitmapShader(
            BitmapFactory.decodeResource(resources, tile, options), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT
        ).apply {
            val scale = resources.displayMetrics.density / 3f
            setLocalMatrix(Matrix().apply { setScale(scale, scale) })
        }
        if (color != null) colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /**
     * [source] 를 따라가며 [amount] 안에서 흔든 길.
     *
     * @param seed 같은 값이면 늘 같은 모양이다. 화면을 다시 그릴 때 선이 떨리지 않게 한다.
     * @param overlap 닫힌 길에서 시작한 곳을 이만큼 지나쳐 멈춘다
     */
    fun roughen(source: Path, density: Float, seed: Int, amount: Float, overlap: Float = 0f): Path {
        val measure = PathMeasure(source, false)
        val out = Path()
        val at = FloatArray(2)
        val direction = FloatArray(2)
        val step = 2 * density
        var contour = seed * 7.3f
        do {
            val length = measure.length
            if (length <= 0f) continue
            val end = if (measure.isClosed) length + overlap else length
            // 짧은 선은 흔들림도 작아야 모양이 남는다
            val swing = amount * (length / (24 * density)).coerceIn(0.3f, 1f)
            val count = max(1, (end / step).toInt())
            for (i in 0..count) {
                val distance = end * i / count
                measure.getPosTan(if (distance > length) distance - length else distance, at, direction)
                val t = distance / (9 * density)
                val shift = swing * (0.55f * sin(t * 0.7f + contour) + 0.3f * sin(t * 1.9f + contour * 2.1f) + 0.15f * sin(t * 4.3f + contour * 3.7f))
                val x = at[0] - direction[1] * shift
                val y = at[1] + direction[0] * shift
                if (i == 0) out.moveTo(x, y) else out.lineTo(x, y)
            }
            contour += 2.4f
        } while (measure.nextContour())
        return out
    }
}

/**
 * 글자를 연필로 칠한 것처럼 그린다. 연필 모양이 아니면 그대로 둔다.
 * 결은 투명도만 있는 그림이라, 색은 글자마다 정한 색이 그대로 나온다.
 */
fun Paint.drawWithPencil(resources: Resources) {
    if (!Pencil.isOn(resources)) return
    val options = BitmapFactory.Options().apply { inScaled = false }
    val grain = BitmapFactory.decodeResource(resources, R.drawable.pencil_grain_text, options).extractAlpha()
    shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
        val scale = resources.displayMetrics.density / 3f
        setLocalMatrix(Matrix().apply { setScale(scale, scale) })
    }
}

/** 제목은 Toolbar 가 스스로 만들어 [PencilViewInflater] 를 거치지 않는다. 제목을 정한 뒤에 부른다. */
fun Toolbar.drawTitleWithPencil() =
    children.filterIsInstance<TextView>().filter { it.text == title }.forEach { it.paint.drawWithPencil(resources) }

/** 연필 모양의 화면을 만들 때 글자 칸마다 연필 결을 입힌다 (values-night/themes.xml 이 쓴다). */
class PencilViewInflater : MaterialComponentsViewInflater() {
    override fun createTextView(context: Context, attrs: AttributeSet?): AppCompatTextView =
        super.createTextView(context, attrs).apply {
            // 작은 글자는 결이 있으면 흐려 읽기 어렵다
            if (textSize >= 15 * resources.displayMetrics.density) paint.drawWithPencil(resources)
        }
}

/** 화면이 직접 긋는 선. 연필 모양이면 연필로, 아니면 반듯하게 긋는다. */
class PaperLine(private val context: Context, @ColorRes color: Int, widthDp: Float) {
    private val density = context.resources.displayMetrics.density
    private val pencil = Pencil.isOn(context.resources)
    private val paint = (
        if (pencil) Pencil.paint(context.resources, R.drawable.pencil_grain, context.getColor(color))
        else Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = context.getColor(color) }
    ).apply {
        style = Paint.Style.STROKE
        strokeWidth = widthDp * density
    }
    private val drawn = HashMap<List<Float>, Path>()

    fun draw(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) {
        if (!pencil) return canvas.drawLine(x0, y0, x1, y1, paint)
        val key = listOf(x0, y0, x1, y1)
        if (drawn.size > 8) drawn.clear()   // 크기가 바뀐 뒤의 옛 선
        val path = drawn.getOrPut(key) {
            Pencil.roughen(Path().apply { moveTo(x0, y0); lineTo(x1, y1) }, density, key.hashCode() % 50, 0.9f * density)
        }
        canvas.drawPath(path, paint)
    }

    fun drawRoundRect(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
        if (!pencil) return canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        // 옆선만 긋는다. 이어진 칸마다 흔들림이 달라도 끊겨 보이지 않게 거의 반듯하다.
        val path = Path().apply { addRoundRect(left, top, right, bottom, radius, radius, Path.Direction.CW) }
        canvas.drawPath(Pencil.roughen(path, density, 3, 0.35f * density), paint)
    }
}

/**
 * 연필로 그린 테두리, 칠한 면, 그림. `drawable-night` 의 XML 에서 쓴다.
 *
 * 그림이면 `strokes`(선)와 `shades`(연한 빗금) 에 길을 적고, 아니면 `outline` 모양을 칸에 맞춰 그린다.
 * 색은 여기서 정하므로 밖에서 주는 tint 는 쓰지 않는다.
 */
class PencilDrawable : Drawable() {
    private var density = 1f
    private var outline = RECT
    private var radius = 0f
    private var strokeWidth = 0f
    private var dashed = false
    private var width = -1
    private var height = -1
    private var viewportWidth = 0f
    private var viewportHeight = 0f
    private var strokes: Path? = null
    private var shades: Path? = null

    private var fill: Paint? = null
    private var hatch: Paint? = null
    private var line = Paint()

    private var fillPath = Path()
    private var hatchArea = Path()
    private var hatchLines = Path()
    private var first = Path()
    private var second = Path()

    override fun inflate(r: Resources, parser: XmlPullParser, attrs: AttributeSet, theme: Resources.Theme?) {
        val a = theme?.obtainStyledAttributes(attrs, R.styleable.PencilDrawable, 0, 0)
            ?: r.obtainAttributes(attrs, R.styleable.PencilDrawable)
        try {
            density = r.displayMetrics.density
            outline = a.getInt(R.styleable.PencilDrawable_outline, RECT)
            radius = a.getDimension(R.styleable.PencilDrawable_android_radius, 0f)
            strokeWidth = a.getDimension(R.styleable.PencilDrawable_lineWidth, 0f)
            dashed = a.getBoolean(R.styleable.PencilDrawable_dashed, false)
            width = a.getDimensionPixelSize(R.styleable.PencilDrawable_android_width, -1)
            height = a.getDimensionPixelSize(R.styleable.PencilDrawable_android_height, -1)
            viewportWidth = a.getFloat(R.styleable.PencilDrawable_viewWidth, 0f)
            viewportHeight = a.getFloat(R.styleable.PencilDrawable_viewHeight, 0f)
            strokes = a.getString(R.styleable.PencilDrawable_strokes)?.let(PathParser::createPathFromPathData)
            shades = a.getString(R.styleable.PencilDrawable_shades)?.let(PathParser::createPathFromPathData)

            val color = a.getColor(R.styleable.PencilDrawable_android_color, 0)
            line = Pencil.paint(r, R.drawable.pencil_grain, color).apply { style = Paint.Style.STROKE }
            if (shades != null) hatch = Paint(line).apply { alpha = 110 }
            fill = when (a.getInt(R.styleable.PencilDrawable_fill, NONE)) {
                PAPER -> Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = a.getColor(R.styleable.PencilDrawable_paperColor, 0) }
                SHADE -> Pencil.paint(r, R.drawable.pencil_shade)
                else -> null
            }
        } finally {
            a.recycle()
        }
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        if (bounds.isEmpty) return
        fillPath = Path(); hatchLines = Path()
        val picture = strokes
        val clean = Path()
        var swing = 0.9f * density
        var overlap = 0f
        if (picture != null) {
            val matrix = Matrix().apply {
                setScale(bounds.width() / viewportWidth, bounds.height() / viewportHeight)
                postTranslate(bounds.left.toFloat(), bounds.top.toFloat())
            }
            picture.transform(matrix, clean)
            overlap = 3 * density
            swing = (bounds.width() / density / 60f).coerceIn(0.45f, 1.3f) * density
            shades?.let {
                hatchArea = Path().apply { it.transform(matrix, this) }
                hatchLines = hatchOver(hatchArea)
            }
        } else {
            val half = strokeWidth / 2 + if (strokeWidth > 0f) 0.6f * density else 0f
            val box = RectF(bounds).apply { inset(half, half) }
            when (outline) {
                OVAL -> clean.addOval(box, Path.Direction.CW)
                TOP -> clean.apply { moveTo(box.left, box.top); lineTo(box.right, box.top) }
                BOTTOM -> clean.apply { moveTo(box.left, box.bottom); lineTo(box.right, box.bottom) }
                MIDDLE -> addLine(clean, box.left, box.right, bounds.exactCenterY())
                else -> clean.addRoundRect(box, radius, radius, Path.Direction.CW)
            }
            swing = (minOf(bounds.width(), bounds.height()) / density / 45f).coerceIn(0.35f, 0.9f) * density
            if (outline != TOP && outline != BOTTOM && outline != MIDDLE) {
                overlap = 6 * density
                fillPath = Pencil.roughen(clean, density, 1, swing).apply { close() }
            } else if (fill != null) {
                fillPath = Path().apply { addRect(RectF(bounds), Path.Direction.CW) }
            }
        }
        first = Pencil.roughen(clean, density, 1, swing, overlap)
        second = Pencil.roughen(clean, density, 4, swing)
    }

    private fun addLine(path: Path, left: Float, right: Float, y: Float) {
        if (!dashed) { path.moveTo(left, y); path.lineTo(right, y); return }
        var x = left
        while (x < right) {
            path.moveTo(x, y)
            path.lineTo(minOf(x + 5 * density, right), y)
            x += 10 * density
        }
    }

    /** [area] 를 덮는 빗금. 그릴 때 [area] 로 잘라 낸다. */
    private fun hatchOver(area: Path): Path {
        val box = RectF().also { area.computeBounds(it, true) }
        val lines = Path()
        var x = box.left - box.height()
        while (x < box.right) {
            lines.moveTo(x, box.bottom)
            lines.lineTo(x + box.height(), box.top)
            x += 3.4f * density
        }
        return Pencil.roughen(lines, density, 9, 1.2f * density)
    }

    override fun draw(canvas: Canvas) {
        fill?.let { canvas.drawPath(fillPath, it) }
        hatch?.let {
            it.strokeWidth = 1.3f * density
            canvas.save()
            canvas.clipPath(hatchArea)
            canvas.drawPath(hatchLines, it)
            canvas.restore()
        }
        if (strokeWidth <= 0f) return
        val alpha = line.alpha
        line.strokeWidth = strokeWidth
        canvas.drawPath(first, line)
        line.strokeWidth = strokeWidth * 0.6f
        line.alpha = alpha * 6 / 10
        canvas.drawPath(second, line)
        line.alpha = alpha
    }

    override fun getIntrinsicWidth() = width
    override fun getIntrinsicHeight() = height
    override fun setAlpha(alpha: Int) { line.alpha = alpha; fill?.alpha = alpha }
    override fun getAlpha() = line.alpha
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    /**
     * 안드로이드는 버튼 배경을 한 번 만들어 여러 버튼에 나눠 준다. 이것이 없으면 리플 안의 이 그림을
     * 복사하지 않고 함께 써서, 다른 버튼의 크기에 맞춘 모양이 남아 끝이 잘린다.
     */
    override fun getConstantState(): ConstantState = object : ConstantState() {
        override fun newDrawable(): Drawable = copy()
        override fun getChangingConfigurations() = ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_DENSITY
    }

    /** 설정은 같고 크기와 길은 따로인 그림. */
    private fun copy() = PencilDrawable().also {
        it.density = density
        it.outline = outline
        it.radius = radius
        it.strokeWidth = strokeWidth
        it.dashed = dashed
        it.width = width
        it.height = height
        it.viewportWidth = viewportWidth
        it.viewportHeight = viewportHeight
        it.strokes = strokes
        it.shades = shades
        it.fill = fill?.let(::Paint)
        it.hatch = hatch?.let(::Paint)
        it.line = Paint(line)
    }

    private companion object {
        // attrs.xml 의 outline
        const val RECT = 0
        const val OVAL = 1
        const val TOP = 2
        const val BOTTOM = 3
        const val MIDDLE = 4
        // attrs.xml 의 fill
        const val NONE = 0
        const val PAPER = 1
        const val SHADE = 2
    }
}

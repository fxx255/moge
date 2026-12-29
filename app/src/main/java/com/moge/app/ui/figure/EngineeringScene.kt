package com.moge.app.ui.figure

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.plotRatio
import com.moge.app.domain.plot.validateEngineering
import com.moge.app.ui.figure.FigureScene.Phase
import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs

/** A single vector display list drives live ink, the cached image and print export.
 * Use a stable typographic grid so labels never jump when the final PNG replaces a preview. */
internal fun engineeringScene(spec: PlotSpec, theme: PlotBitmapRenderer.Theme): FigureScene {
    spec.validateEngineering()
    val ink = EngineeringInk(spec, theme)
    when {
        spec.poleZero != null -> ink.poleZero(spec.poleZero)
        spec.bode != null -> ink.bode(spec.bode)
        spec.timing != null -> ink.timing(spec.timing)
    }
    return ink.scene.build()
}

internal class EngineeringInk(val spec: PlotSpec, val theme: PlotBitmapRenderer.Theme) {
    val width = 1000f
    val height = width * spec.plotRatio()
    val scene = FigureSceneBuilder(width, height, theme.background)
    val blue = theme.seriesColors[0]
    val red = theme.seriesColors[1]
    val green = theme.seriesColors[2]
    private val labels = PlotAnnotationPainter(2.5f, theme)
    private val type = Typeface.create("sans-serif", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG)

    fun header(defaultTitle: String, note: String) = scene.layer("header", Phase.FRAME) { c ->
        val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = blue }
        c.drawRoundRect(36f, 33f, 44f, 69f, 4f, 4f, mark)
        labels.labelBounds = RectF(59f, 8f, 706f, 85f)
        val title = spec.title.ifBlank { defaultTitle }
        val size = (37f * 638f / labels.smartTextWidth(title, 37f).coerceAtLeast(1f)).coerceIn(25f, 37f)
        labels.drawSmartText(c, title, 63f, 63f, size, theme.text)
        text(c, note, 960f, 52f, 26f, theme.subText, Paint.Align.RIGHT, 238f)
        c.drawLine(36f, 94f, 964f, 94f, pen(theme.grid, 2f))
    }

    fun pen(ink: Int, thickness: Float = 2f, dashed: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = thickness
        if (dashed) pathEffect = DashPathEffect(floatArrayOf(9f, 9f), 0f)
    }

    fun tint(ink: Int, alpha: Int = 30) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        this.alpha = alpha
    }

    /** Plain axis data must remain legible and literal, including hex words and edge names. */
    fun text(
        c: Canvas, value: String, x: Float, centerY: Float, size: Float = 25f,
        color: Int = theme.text, align: Paint.Align = Paint.Align.CENTER,
        maxWidth: Float = 220f, bold: Boolean = false,
    ) {
        if (maxWidth <= 0f || value.isBlank()) return
        with(letters) {
            typeface = if (bold) medium else type
            textAlign = align
            this.color = color
            textSize = size
            textScaleX = 1f
            val actual = measureText(value).coerceAtLeast(1f)
            if (actual > maxWidth) {
                textSize *= (maxWidth / actual).coerceAtLeast(.76f)
                textScaleX = (maxWidth / measureText(value)).coerceAtMost(1f)
            }
            c.drawText(value, x, centerY - (ascent() + descent()) / 2f, this)
        }
    }

    fun arrow(c: Canvas, x: Float, y: Float, dx: Float, dy: Float, color: Int, length: Float = 14f) {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x - length * (dx - dy * .52f), y - length * (dy + dx * .52f))
            lineTo(x - length * (dx + dy * .52f), y - length * (dy - dx * .52f))
            close()
        }
        c.drawPath(path, tint(color, 255))
    }
}

internal class PlotPanel(
    val bounds: RectF, private val xMin: Double, xMax: Double, private val yMin: Double, private val yMax: Double,
) {
    private val horizontal = xMax - xMin
    private val vertical = yMax - yMin
    init {
        require(horizontal.isFinite() && horizontal > 0 && vertical.isFinite() && vertical > 0)
    }
    fun x(value: Double) = bounds.left + projectDistance(value, xMin, horizontal, bounds.width())
    fun y(value: Double) = bounds.bottom - projectDistance(value, yMin, vertical, bounds.height())

    /** Clip in data space before creating Float coordinates or measuring ink.
     * Saturating out-of-view coordinates would move a steep trace's crossing. */
    fun trace(xs: List<Double>, ys: List<Double>, lengths: SampleLengths? = null): Path = Path().apply {
        require(xs.size == ys.size)
        for (i in 1 until xs.size) {
            val a = ys[i - 1]
            val b = ys[i]
            if (maxOf(a, b) < yMin || minOf(a, b) > yMax) {
                lengths?.segment(i)
                continue
            }
            val start = xs[i - 1]
            val end = xs[i]
            fun crossing(edge: Double) = x(start + (end - start) * ((edge - a) / (b - a)))
            val entry = a.coerceIn(yMin, yMax)
            val exit = b.coerceIn(yMin, yMax)
            val x1 = if (entry == a) x(start) else crossing(entry)
            val x2 = if (exit == b) x(end) else crossing(exit)
            val y1 = y(entry)
            val y2 = y(exit)
            if (entry != a || i == 1) moveTo(x1, y1)
            lineTo(x2, y2)
            lengths?.segment(i, x2 - x1, y2 - y1)
        }
    }
}

/** Labels are short by default. A zoomed-in window must not show a row of
 * identical frequencies or claim a non-integral boundary is an integer. */
internal fun axisNumber(value: Double, precision: Int = 7): String {
    if (value == 0.0) return "0"
    val number = BigDecimal.valueOf(value).round(MathContext(precision)).stripTrailingZeros()
    if (abs(value) >= .001 && abs(value) < 100_000) return number.toPlainString()
    val exponent = number.precision() - 1 - number.scale()
    return number.movePointLeft(exponent).toPlainString() + "e" + exponent
}

internal fun tickLabels(values: List<Double>): List<String> {
    val unique = values.distinct().size
    for (digits in 7..13 step 2) {
        val labels = values.map { axisNumber(it, digits) }
        if (labels.distinct().size == unique) return labels
    }
    return values.map { it.toString() }
}

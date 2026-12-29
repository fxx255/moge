package com.moge.app.ui.figure

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.moge.app.domain.plot.ConvergenceRegion
import com.moge.app.domain.plot.PoleZeroSpec
import com.moge.app.domain.plot.equalAspectSize
import com.moge.app.domain.plot.niceTicks
import com.moge.app.ui.figure.FigureScene.Phase
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sqrt

internal fun EngineeringInk.poleZero(model: PoleZeroSpec) {
    val z = model.domain == "z"
    header(if (z) "H(z)" else "H(s)", if (z) "z · Re + j Im" else "s = σ + jω")
    val extent = model.extent()
    val left = spec.x.min ?: -extent
    val right = spec.x.max ?: extent
    val low = spec.y.min ?: -extent
    val high = spec.y.max ?: extent
    val (w, h) = equalAspectSize(604f, 604f, right - left, high - low)
    val b = RectF(403f - w / 2f, 442f - h / 2f, 403f + w / 2f, 442f + h / 2f)
    val view = PlotPanel(b, left, right, low, high)
    val ox = view.x(0.0)
    val oy = view.y(0.0)
    val scale = w / (right - left)
    val far = hypot(maxOf(abs(left), abs(right)), maxOf(abs(low), abs(high)))
    val near = hypot(0.0.coerceIn(left, right), 0.0.coerceIn(low, high))
    fun circle(r: Double, fill: Boolean = false) = Path().apply {
        if (r <= 0 || r !in near..far) return@apply
        if (r * scale <= 16_000) {
            addCircle(ox, oy, (r * scale).toFloat(), Path.Direction.CW)
            return@apply
        }
        // A tight zoom may put the centre trillions of pixels away. Never
        // measure/dash that whole circle or round its centre to a huge Float.
        // In this window only one branch of x²+y²=r² can intersect the panel.
        val solveX = abs(left + right) >= abs(low + high)
        val direction = sign(if (solveX) left + right else low + high)
        for (i in 0..24) {
            val t = i / 24.0
            val u = if (solveX) high - (high - low) * t else left + (right - left) * t
            val v = direction * sqrt((r - u) * (r + u))
            val x = view.x(if (solveX) v else u)
            val y = view.y(if (solveX) u else v)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        if (fill) {
            if (solveX) {
                val inside = if (direction > 0) b.left else b.right
                lineTo(inside, b.bottom); lineTo(inside, b.top)
            } else {
                val inside = if (direction > 0) b.bottom else b.top
                lineTo(b.right, inside); lineTo(b.left, inside)
            }
            close()
        }
    }
    model.roc?.let { region ->
        scene.layer("roc", Phase.FILL, bounds = b) { c ->
            c.withSave {
                clipRect(b)
                val shade = tint(green, if (theme == PlotBitmapRenderer.Theme.DARK) 40 else 27)
                if (z) {
                    val area = Path().apply {
                        fillType = Path.FillType.EVEN_ODD
                        fun disk(radius: Double) {
                            if (radius >= far) addRect(b, Path.Direction.CW) else addPath(circle(radius, fill = true))
                        }
                        disk(region.max ?: far)
                        region.min?.let(::disk)
                    }
                    drawPath(area, shade)
                } else {
                    val start = region.min?.let(view::x)?.coerceIn(b.left, b.right) ?: b.left
                    val end = region.max?.let(view::x)?.coerceIn(b.left, b.right) ?: b.right
                    if (end > start) drawRect(start, b.top, end, b.bottom, shade)
                }
            }
        }
    }
    scene.layer("axes", Phase.FRAME) { c ->
        val grid = pen(theme.grid, 1.8f)
        val horizontal = niceTicks(left, right, if (w > 400) 6 else 3)
        val vertical = niceTicks(low, high, if (h > 400) 6 else 3)
        val tickWidth = if (horizontal.size > 1) {
            val spacing = view.x(horizontal[1]) - view.x(horizontal[0])
            if (spacing > 0f) (spacing * kotlin.math.ceil(68f / spacing) - 6f).coerceIn(62f, 112f) else 62f
        } else 112f
        var lastX = Float.NEGATIVE_INFINITY
        var lastY = Float.POSITIVE_INFINITY
        for ((tick, label) in horizontal.zip(tickLabels(horizontal))) {
            val x = view.x(tick)
            c.drawLine(x, b.top, x, b.bottom, grid)
            if (x - lastX < 68f) continue
            text(c, label, x, b.bottom + 30f, 25f, theme.subText, maxWidth = tickWidth)
            lastX = x
        }
        for ((tick, label) in vertical.zip(tickLabels(vertical))) {
            val y = view.y(tick)
            c.drawLine(b.left, y, b.right, y, grid)
            if (lastY - y < 34f) continue
            text(c, label, b.left - 16f, y, 25f, theme.subText, Paint.Align.RIGHT, 76f)
            lastY = y
        }
        c.drawRect(b, pen(theme.grid, 2f))
        val axis = pen(theme.axis, 2.8f)
        val y = oy.coerceIn(b.top, b.bottom)
        val x = ox.coerceIn(b.left, b.right)
        c.drawLine(b.left, y, b.right + 17f, y, axis)
        c.drawLine(x, b.bottom, x, b.top - 16f, axis)
        arrow(c, b.right + 21f, y, 1f, 0f, theme.axis)
        arrow(c, x, b.top - 20f, 0f, -1f, theme.axis)
        val nearRight = x > b.right - 90f
        text(c, if (z) "Re(z)" else "σ", b.right + 4f, if (y < b.top + 70f) b.top + 62f else y - 25f,
            26f, theme.text, Paint.Align.RIGHT)
        text(c, if (z) "Im(z)" else "jω", x + (if (nearRight) -15f else 15f), b.top + 20f,
            26f, theme.text, if (nearRight) Paint.Align.RIGHT else Paint.Align.LEFT)
    }
    if (z) scene.stroke("unit-circle", 0, circle(1.0), pen(theme.axis, 2.6f, dashed = true), b)
    model.roc?.let {
        listOfNotNull(it.min, it.max).forEachIndexed { i, value ->
            val edge = if (z) circle(value) else Path().apply {
                if (value in left..right) { moveTo(view.x(value), b.top); lineTo(view.x(value), b.bottom) }
            }
            scene.stroke("boundary:$i", 1, edge, pen(green, 3.1f, dashed = true), b)
        }
    }

    fun roots(points: List<List<Double>>, pole: Boolean) {
        // -0.0 (for instance from a conjugate pair) and +0.0 are one location.
        val groups = points.groupingBy { (x, y) -> (x + 0.0) to (y + 0.0) }.eachCount()
        groups.entries.forEachIndexed { index, (point, count) ->
            val (real, imaginary) = point
            if (real !in left..right || imaginary !in low..high) return@forEachIndexed
            val x = view.x(real)
            val y = view.y(imaginary)
            val color = if (pole) red else blue
            val key = if (pole) "p:$index" else "z:$index"
            val mark = Path().apply {
                if (pole) {
                    moveTo(x - 10f, y - 10f); lineTo(x + 10f, y + 10f)
                    moveTo(x - 10f, y + 10f); lineTo(x + 10f, y - 10f)
                } else addCircle(x, y, 14f, Path.Direction.CW)
            }
            scene.stroke(key, 2 + index, mark, pen(color, 5.4f))
            if (count > 1) scene.layer("order:$key", Phase.LABEL, bounds = RectF(x - 60f, y - 55f, x + 60f, y + 55f)) {
                text(it, count.toString(), x + (if (x > b.right - 36f) -24f else 24f),
                    y + (if (y < b.top + 36f) 24f else -24f), 24f, color, bold = true)
            }
        }
    }
    roots(model.zeros, false)
    roots(model.poles, true)
    scene.layer("legend", Phase.LABEL) { c ->
        c.drawLine(760f, 142f, 760f, 740f, pen(theme.grid))
        c.drawCircle(808f, 193f, 13f, pen(blue, 5f))
        text(c, "Z · " + model.zeros.size, 847f, 193f, 30f, blue, Paint.Align.LEFT, 115f, true)
        c.drawLine(798f, 253f, 818f, 273f, pen(red, 5f))
        c.drawLine(798f, 273f, 818f, 253f, pen(red, 5f))
        text(c, "P · " + model.poles.size, 847f, 263f, 30f, red, Paint.Align.LEFT, 115f, true)
        if (z) {
            c.drawLine(792f, 339f, 831f, 339f, pen(theme.axis, 3f, dashed = true))
            text(c, "|z| = 1", 847f, 339f, 26f, theme.axis, Paint.Align.LEFT, 115f)
        }
        model.roc?.let { legend(c, it, z) }
    }
}

private fun EngineeringInk.legend(c: Canvas, region: ConvergenceRegion, z: Boolean) {
    c.drawRoundRect(786f, 416f, 966f, 584f, 18f, 18f, tint(green, 26))
    text(c, "ROC", 876f, 450f, 28f, green, bold = true)
    val key = if (z) "|z|" else "σ"
    val edges = listOfNotNull(region.min, region.max)
    val lines = tickLabels(edges).mapIndexed { index, value ->
        key + (if (index == 0 && region.min != null) " > " else " < ") + value
    }
    lines.forEachIndexed { i, line ->
        text(c, line, 876f, if (lines.size == 1) 526f else 505f + 44 * i, 26f, theme.text, maxWidth = 158f)
    }
}

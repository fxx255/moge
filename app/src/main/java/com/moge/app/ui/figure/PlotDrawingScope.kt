package com.moge.app.ui.figure

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** Per-draw scratch state; never share Paint or Path instances across frames. */
internal class PlotDrawingScope(
    val canvas: Canvas,
    val projection: PlotCoordinateProjector,
    private val density: Float,
    val theme: PlotBitmapRenderer.Theme,
    val annotations: PlotAnnotationPainter,
    private val recording: FigureSceneBuilder? = null,
) {
    val plotBounds = with(projection) { RectF(drawX, drawY, drawX + drawW, drawY + drawH) }
    val polarClip = projection.polarViewport?.let {
        Path().apply { addCircle(it.centerX, it.centerY, it.radiusPx, Path.Direction.CW) }
    }
    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun dp(v: Float) = v * density

    /** 画折线：null 处断开——发散点（1/x 在 0 等）绝不能连成一条竖直长线。 */
    fun drawPolyline(
        pts: List<Pair<Double, Double?>>,
        color: Int,
        width: Float,
        style: String,
        index: Int,
        boundary: Boolean = false,
    ) {
        linePaint.color = color
        linePaint.strokeWidth = dp(width)
        linePaint.strokeCap = Paint.Cap.ROUND
        linePaint.strokeJoin = Paint.Join.ROUND
        linePaint.pathEffect = lineEffect(style)

        val path = Path()
        val lengths = if (recording != null && !boundary && projection.spec.series[index].points != null)
            SampleLengths(pts.size) else null
        var lastX = 0f
        var lastY = 0f
        var started = false
        for ((i, point) in pts.withIndex()) {
            val (x, y) = point
            if (y == null || !y.isFinite()) {
                lengths?.segment(i)
                started = false
                continue
            }
            val px = projection.sx(x)
            val py = projection.sy(y)
            if (!px.isFinite() || !py.isFinite()) {
                lengths?.segment(i)
                started = false
                continue
            }
            if (!started) {
                path.moveTo(px, py)
                lengths?.segment(i)
                started = true
            } else {
                path.lineTo(px, py)
                lengths?.segment(i, px - lastX, py - lastY)
            }
            lastX = px
            lastY = py
        }
        if (recording != null) {
            val key = if (boundary) "boundary:$index" else "series:$index"
            recording.stroke(key, index, path, linePaint, plotBounds, polarClip, pts.size, lengths)
        } else canvas.drawPath(path, linePaint)
        linePaint.pathEffect = null
    }

    fun plotColor(custom: String?, index: Int): Int =
        custom?.takeIf { value ->
            value.length == 7 && value[0] == '#' && value.drop(1).all { it in "0123456789abcdefABCDEF" }
        }?.let(Color::parseColor)
            ?: theme.seriesColors[Math.floorMod(index, theme.seriesColors.size)]

    fun lineEffect(style: String): DashPathEffect? = when (style) {
        "dashed" -> DashPathEffect(floatArrayOf(dp(7f), dp(4f)), 0f)
        "dotted" -> DashPathEffect(floatArrayOf(dp(1f), dp(4f)), 0f)
        "dashdot" -> DashPathEffect(floatArrayOf(dp(9f), dp(4f), dp(1f), dp(4f)), 0f)
        else -> null
    }

    fun drawMarker(x: Float, y: Float, radius: Float, shape: String, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = if (shape == "open_circle" || shape == "cross") Paint.Style.STROKE else Paint.Style.FILL
            strokeWidth = dp(1.6f)
        }
        when (shape) {
            "square" -> canvas.drawRect(x - radius, y - radius, x + radius, y + radius, paint)
            "diamond", "triangle" -> {
                val path = Path().apply {
                    moveTo(x, y - radius)
                    lineTo(x + radius, if (shape == "diamond") y else y + radius)
                    if (shape == "diamond") lineTo(x, y + radius)
                    lineTo(x - radius, if (shape == "diamond") y else y + radius)
                    close()
                }
                canvas.drawPath(path, paint)
            }
            "cross" -> {
                canvas.drawLine(x - radius, y - radius, x + radius, y + radius, paint)
                canvas.drawLine(x - radius, y + radius, x + radius, y - radius, paint)
            }
            else -> {
                if (shape == "open_circle") {
                    fillPaint.color = theme.background
                    canvas.drawCircle(x, y, radius, fillPaint)
                }
                canvas.drawCircle(x, y, radius, paint)
            }
        }
    }

    fun drawRegion(path: Path, color: Int, opacity: Double, pattern: String) {
        fillPaint.color = withAlpha(color, (opacity * 255).toInt())
        fillPaint.pathEffect = null
        if (pattern == "solid") { canvas.drawPath(path, fillPaint); return }
        val save = canvas.save()
        canvas.clipPath(path)
        linePaint.color = withAlpha(color, (opacity * 255).toInt())
        linePaint.strokeWidth = dp(1f)
        linePaint.pathEffect = null
        val bounds = plotBounds
        val spacing = dp(8f).coerceAtLeast(4f)
        var x = bounds.left - bounds.height()
        while (x <= bounds.right) {
            canvas.drawLine(x, bounds.bottom, x + bounds.height(), bounds.top, linePaint)
            if (pattern == "crosshatch") canvas.drawLine(x, bounds.top, x + bounds.height(), bounds.bottom, linePaint)
            x += spacing
        }
        canvas.restoreToCount(save)
    }

    fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(
            alpha.coerceIn(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color),
        )
}

/** 坐标轴线宽（dp）：比网格（0.8）与曲线（2+）之间取一档，保证「看得见但不喧宾夺主」。 */
internal const val AXIS_STROKE_DP = 1.5f

package com.moge.app.ui.figure

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import com.moge.app.domain.plot.*
import kotlin.math.abs
import kotlin.math.min
import ru.noties.jlatexmath.JLatexMathDrawable

internal enum class LabelPlacement { Fixed, Nearby, Point, Annotation }

/** Measure first, then position the queued labels around axes, strokes and markers. */
internal class PlotAnnotationPainter(
    private val density: Float,
    private val theme: PlotBitmapRenderer.Theme,
) {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    /**
     * 公式绘制器缓存：同一个图里轴标签/图例常重复出现，缓存避免反复走 TeX 解析。
     * key 是「latex + 字号」，值是已经量好尺寸的 drawable。
     */
    private val texCache = HashMap<String, JLatexMathDrawable>()

    /**
     * 标签夹取边界（画布坐标）。绘制过程中会被临时收紧到**绘图区**，
     * 保证图内的注释/标记标签不会画到图片外面。
     */
    var labelBounds: RectF = RectF()
    private data class PendingLabel(val raw: String, val x: Float, val baseline: Float, val size: Float,
        val color: Int, val centered: Boolean, val bounds: RectF, val placement: LabelPlacement, val matrix: Matrix,
        val anchorRadius: Float)
    private data class MeasuredLabel(val source: PendingLabel, val above: Float, val initial: LabelRect)
    private var pendingLabels: MutableList<PendingLabel>? = null
    var labelPlacement = LabelPlacement.Fixed
    internal val labelPlacements = mutableListOf<Pair<String, LabelRect>>()

    private fun dp(v: Float) = v * density

    /**
     * 画一段文本，**自动识别 LaTeX 并排版**。
     *
     * 图上的标题 / 轴标签 / 图例都是模型自由填的字符串，它经常直接塞 `$S_c(f)$`、
     * `\frac{1}{T}`、`\sum`，也经常**中英混排**（「功率谱密度 $S_c(f)$」）。
     *
     * 关键约束：**公式片段里绝不能出现中文**。JLatexMath 的字体没有 CJK 字形，
     * 汉字宽度退化为 0（实测：`功率谱功率谱功率谱` 量出的宽度与单个「功率谱」
     * 完全相同，都是 12px）⇒ 所有汉字堆在同一坐标，图上文字重叠成一团。
     * 所以 [splitLabelPieces] 会把标签切成「公式 / 普通文字」交替的片段，
     * 公式交给 JLatexMath、其余交给 Canvas 文字，逐段排布。
     *
     * 公式排不出来（写法不合法）时**回落到纯文本**，绝不让绘图整体失败。
     * [alignCenter] 为 true 时 [x] 表示整段的中心，否则表示左边界；[baselineY] 是文字基线。
     *
     * **夹取**：标签会按 [labelBounds] 收进可视区——图内注释传 **绘图区** 边界，
     * 于是贴着右边缘的注释不会画到图片外面去（用户反馈的「注释文字右侧溢出图片」）。
     * 装不下时先**左移贴左边界**；连左对齐都装不下（标签比可视区还宽）才**截断加省略号**，
     * 保证任何情况下都不会有文字画到边界之外。
     */
    fun drawSmartText(
        canvas: Canvas,
        raw: String,
        x: Float,
        baselineY: Float,
        textSizePx: Float,
        color: Int,
        alignCenter: Boolean = false,
        anchorRadius: Float = 0f,
    ) {
        pendingLabels?.let {
            it += PendingLabel(raw, x, baselineY, textSizePx, color, alignCenter, RectF(labelBounds), labelPlacement,
                Matrix(canvas.matrix), anchorRadius)
            return
        }
        val pieces = splitLabelPieces(raw)
        if (pieces.isEmpty()) return
        val bounds = labelBounds
        val gap = if (pieces.size > 1) dp(3f) else 0f

        // 先按原始请求安排起点，再按可视宽度裁掉装不下的尾部片段。
        // 决策部分抽成纯函数 [planLabelLayout]，便于在单测里精确验证
        // （Robolectric 的 Paint.measureText 每字符恒返回 1px，无法用真实排版验证）。
        val widths = pieces.map { pieceWidth(it, textSizePx) }
        val plan = planLabelLayout(
            widths = widths,
            gap = gap,
            ellipsisWidth = ellipsisWidth(textSizePx),
            anchorX = x,
            alignCenter = alignCenter,
            leftLimit = bounds.left,
            rightLimit = bounds.right,
        )
        if (!plan.visible) return
        var cursorX = plan.startX

        for (index in 0 until plan.keepCount) {
            val piece = pieces[index]
            val w = widths[index]
            val latex = piece.latex
            val texWidth = if (latex != null) texWidthOrNull(latex, textSizePx) else null
            val drawable = if (latex != null && texWidth != null) texDrawable(latex, textSizePx) else null
            if (drawable != null) {
                val h = drawable.intrinsicHeight
                // 公式以「视觉垂直居中于原文字行」的方式对齐：基线大致在行高的 72% 处
                val top = baselineY - h * 0.72f
                // 用 canvas 平移定位、给 drawable 一个「原点在 (0,0)」的 bounds：
                // 位置完全由我们决定，不依赖库对 bounds.left/top 的处理方式。
                val save = canvas.save()
                canvas.translate(cursorX, top)
                drawable.setBounds(0, 0, w.toInt(), h)
                // 公式颜色跟随当前主题文字色
                drawable.setColorFilter(color, PorterDuff.Mode.SRC_IN)
                drawable.draw(canvas)
                canvas.restoreToCount(save)
            } else {
                // 纯文本片段；公式不可用时把公式源码按纯文本画出来（带降级替换）
                drawPlainText(canvas, latex ?: piece.text, cursorX, baselineY, textSizePx, color)
            }
            cursorX += w + gap
        }
        if (plan.truncated) {
            drawPlainText(canvas, ELLIPSIS, cursorX, baselineY, textSizePx, color)
        }
    }

    /** 省略号在给定字号下的宽度。 */
    private fun ellipsisWidth(textSizePx: Float): Float {
        textPaint.textSize = textSizePx
        return textPaint.measureText(ELLIPSIS)
    }

    /**
     * 画一段纯文本（含 LaTeX 命令的 Unicode 降级）。
     *
     * 这里也做一次夹取：单个片段本身很长时（一个不带 `$` 的超长中文串）
     * 不会走上面的分段裁剪路径，画到边界外就再也裁不回来了。
     */
    private fun drawPlainText(
        canvas: Canvas,
        raw: String,
        x: Float,
        baselineY: Float,
        textSizePx: Float,
        color: Int,
    ) {
        textPaint.textSize = textSizePx
        textPaint.color = color
        val text = prettifyPlotLabel(raw)
        if (text.isEmpty()) return
        val bounds = labelBounds
        val available = bounds.right - bounds.left
        var draw = text
        if (available > 0f) {
            if (x + textPaint.measureText(draw) > bounds.right) {
                // 二分出能放下的最长前缀（按字符切，末尾补省略号）
                var lo = 0
                var hi = draw.length
                while (lo < hi) {
                    val mid = (lo + hi + 1) / 2
                    val candidate = draw.substring(0, mid) + ELLIPSIS
                    if (x + textPaint.measureText(candidate) <= bounds.right) lo = mid else hi = mid - 1
                }
                draw = if (lo <= 0) ELLIPSIS else draw.substring(0, lo) + ELLIPSIS
            }
        }
        canvas.drawText(draw, x, baselineY, textPaint)
    }

    /**
     * 公式排版的可用宽度；**不可用时返回 null**（构造失败、或量出的尺寸异常）。
     *
     * 尺寸异常必须挡住：零/负宽会让 `setBounds` 变成空矩形（画不出东西），
     * 宽到没边（超过 [MAX_TEX_WIDTH_EM] 个字号）则说明这条公式的度量不可信，
     * 直接把标签挤出画布。两种情况都回落成纯文本更可控。
     */
    private fun texWidthOrNull(latex: String, textSizePx: Float): Float? {
        val drawable = texDrawable(latex, textSizePx) ?: return null
        val w = drawable.intrinsicWidth
        val h = drawable.intrinsicHeight
        if (w <= 0 || h <= 0 || w > textSizePx * MAX_TEX_WIDTH_EM) return null
        return w.toFloat()
    }

    /** 单个片段的绘制宽度。 */
    private fun pieceWidth(piece: LabelPiece, textSizePx: Float): Float {
        val latex = piece.latex
        if (latex != null) {
            texWidthOrNull(latex, textSizePx)?.let { return it }
            return plainTextWidth(latex, textSizePx)
        }
        return plainTextWidth(piece.text, textSizePx)
    }

    private fun plainTextWidth(raw: String, textSizePx: Float): Float {
        textPaint.textSize = textSizePx
        return textPaint.measureText(prettifyPlotLabel(raw))
    }

    /** 量出 [drawSmartText] 会画的总宽度，用于居中/避让。 */
    fun smartTextWidth(raw: String, textSizePx: Float): Float {
        val pieces = splitLabelPieces(raw)
        if (pieces.isEmpty()) return 0f
        val gap = if (pieces.size > 1) dp(3f) else 0f
        return pieces.sumOf { pieceWidth(it, textSizePx).toDouble() }.toFloat() +
            gap * (pieces.size - 1)
    }

    /** Fractions/roots can be taller than a normal line: use their real raster metrics for collisions. */
    fun smartTextExtent(raw: String, size: Float): Pair<Float, Float> {
        textPaint.textSize = size
        var above = -textPaint.fontMetrics.ascent
        var below = textPaint.fontMetrics.descent
        splitLabelPieces(raw).forEach { piece -> piece.latex?.let { tex -> texDrawable(tex, size)?.let {
            above = maxOf(above, it.intrinsicHeight * .72f)
            below = maxOf(below, it.intrinsicHeight * .28f)
        } } }
        return above + 1f to below + 1f
    }

    /** 构造（并缓存）公式 drawable；写法非法时返回 null，由调用方回落到纯文本。 */
    private fun texDrawable(latex: String, textSizePx: Float): JLatexMathDrawable? {
        val key = "$textSizePx::$latex"
        texCache[key]?.let { return it }
        return runCatching {
            JLatexMathDrawable.builder(latex)
                .textSize(textSizePx)
                .color(theme.text)
                .build()
        }.getOrNull()?.also { texCache[key] = it }
    }

    fun begin(width: Float, height: Float) {
        pendingLabels = mutableListOf()
        labelPlacements.clear()
        // 整个画面的绘图范围：所有标签的默认夹取边界。
        labelBounds = RectF(0f, 0f, width, height)
    }

    fun finish(canvas: Canvas, projection: PlotCoordinateProjector, linePaint: Paint) = with(projection) {
        val labels = pendingLabels.orEmpty().toList()
        pendingLabels = null
        val occupied = mutableListOf<LabelRect>()
        val obstacles = if (polarViewport != null) mutableListOf(LabelObstacleLine(polarViewport.centerX, polarViewport.centerY,
            polarViewport.centerX + polarViewport.radiusPx, polarViewport.centerY))
            else mutableListOf(LabelObstacleLine(axisLeft, axisY, axisRight, axisY),
                LabelObstacleLine(yAxisX, yAxisTop, yAxisX, yAxisBottom))
        decisionEdges.forEach { edge -> obstacles += LabelObstacleLine(sx(edge[0].first), sy(edge[0].second), sx(edge[1].first), sy(edge[1].second)) }
        sampled.forEachIndexed { index, points ->
            if (spec.series[index].style != "marker") points.zipWithNext().forEach { (a, b) ->
                if (a.second != null && b.second != null) obstacles += LabelObstacleLine(sx(a.first), sy(a.second!!), sx(b.first), sy(b.second!!))
            }
            if (spec.series[index].style in setOf("marker", "line_marker")) points.forEach { (x, y) ->
                if (y != null && visiblePoint(x, y)) {
                    val radius = dp(maxOf(4f, spec.series[index].markerSize))
                    occupied += LabelRect(sx(x) - radius, sy(y) - radius, sx(x) + radius, sy(y) + radius)
                }
            }
        }
        val measured = labels.sortedBy { it.placement }.map { label ->
            val w = smartTextWidth(label.raw, label.size).coerceAtMost(label.bounds.width())
            val (above, below) = smartTextExtent(label.raw, label.size)
            val x = (if (label.centered) label.x - w / 2 else label.x)
                .coerceIn(label.bounds.left, (label.bounds.right - w).coerceAtLeast(label.bounds.left))
            MeasuredLabel(label, above, LabelRect(x, label.baseline - above, x + w, label.baseline + below))
        }
        val remainingTicks = measured.filter { it.source.placement == LabelPlacement.Nearby }.toMutableList()
        val strokeClearance = dp(maxOf(AXIS_STROKE_DP, spec.series.maxOfOrNull { it.width } ?: 0f)) / 2
        // Labels are drawn over geometry with transparent backgrounds. Their
        // placement avoids collisions; a backing would erase axes and curves.
        for ((label, above, initial) in measured) {
            labelBounds = label.bounds
            val bounds = LabelRect(label.bounds.left, label.bounds.top, label.bounds.right, label.bounds.bottom)
            val box = when (label.placement) {
                LabelPlacement.Fixed -> initial
                LabelPlacement.Nearby -> {
                    remainingTicks.removeAll { it.source === label }
                    // Reserve other ticks before moving this one, including ticks
                    // not drawn yet, so a shift cannot obscure a neighbour.
                    placeNearbyPlotLabel(initial, bounds, occupied + remainingTicks.map { it.initial }, obstacles,
                        maxOf(label.size * .18f, strokeClearance + 1f), maxOffset = label.size * 1.5f) ?: initial
                }
                LabelPlacement.Point -> placePlotLabel(label.x, label.baseline, initial.width, initial.height,
                    bounds, occupied, obstacles, width * .006f, anchorRadius = label.anchorRadius,
                    maxDistance = label.anchorRadius + label.size * 1.25f)
                    ?: placePlotLabel(label.x, label.baseline, initial.width, initial.height,
                        bounds, occupied, obstacles, width * .006f, anchorRadius = label.anchorRadius)
                    ?: initial
                LabelPlacement.Annotation -> placePlotLabel(label.x, label.baseline, initial.width, initial.height,
                    bounds, occupied, obstacles, width * .009f)
                    ?: placePlotLabel(label.x, label.baseline, initial.width, initial.height,
                        LabelRect(width * .01f, height * .075f, width * .99f, height * .98f), occupied, obstacles, width * .009f)
                    ?: initial
            }
            val save = canvas.save()
            canvas.setMatrix(label.matrix)
            val leader = if (label.placement == LabelPlacement.Point || label.placement == LabelPlacement.Annotation)
                plotLabelLeader(label.x, label.baseline, box, label.anchorRadius, width * .003f, label.size * .75f)
                else null
            if (leader != null) {
                val connectorSave = canvas.save()
                occupied.forEach { canvas.clipOutRect(it.left - 2, it.top - 2, it.right + 2, it.bottom + 2) }
                linePaint.color = theme.subText
                linePaint.strokeWidth = width * .001f
                linePaint.pathEffect = null
                canvas.drawLine(leader.x0, leader.y0, leader.x1, leader.y1, linePaint)
                canvas.restoreToCount(connectorSave)
            }
            labelBounds = RectF(0f, 0f, width, height).takeIf {
                label.placement == LabelPlacement.Annotation || label.placement == LabelPlacement.Point
            } ?: label.bounds
            drawSmartText(canvas, label.raw, box.left, box.top + above, label.size, label.color)
            val mapped = RectF(box.left, box.top, box.right, box.bottom)
            label.matrix.mapRect(mapped)
            labelPlacements += label.raw to LabelRect(mapped.left, mapped.top, mapped.right, mapped.bottom)
            occupied += LabelRect(mapped.left, mapped.top, mapped.right, mapped.bottom).padded(width * .004f)
            canvas.restoreToCount(save)
        }
        labelBounds = RectF(0f, 0f, width, height)
    }
}

internal fun PlotDrawingScope.drawTitleAndGuides() = with(projection) {
    // ---- 10. 标题 ----
    if (spec.title.isNotEmpty()) {
        annotations.drawSmartText(canvas, spec.title, width / 2, height * 0.052f, titleSize, theme.text, alignCenter = true)
    }

    // ---- 11. markLine ----
    annotations.labelPlacement = LabelPlacement.Annotation
    // 竖直标记线（`±B/2` 这类**定义域边界**）改成**实线**，并且只画到曲线为止。
    //
    // 教材参考图里这两条边界是实线、从 x 轴升到曲线端点、不越到曲线之上——
    // 早先用贯穿整个绘图区高度的虚线，看起来像「辅助网格线」而不像边界
    // （用户反馈希望更接近参考图）。这里：
    //   · 有曲线经过 ⇒ 画到该 x 处曲线的最高点（端点正好接住曲线）；
    //   · 没有曲线经过（纯标记位置）⇒ 退化为整段实线。
    // 颜色仍用 markLine（比轴线暗），保证边界不抢曲线的视觉重心。
    val markLineSave = canvas.save()
    if (polarClip != null) canvas.clipPath(polarClip)
    for (line in spec.markLines) {
        if (line.x == null) {
            val y = line.y ?: continue
            if (y !in yLo..yHi) { continue }
            linePaint.color = theme.markLine
            linePaint.strokeWidth = dp(MARK_LINE_STROKE_DP)
            linePaint.pathEffect = null
            canvas.drawLine(drawX, sy(y), drawX + drawW, sy(y), linePaint)
            line.label?.let { annotations.drawSmartText(canvas, it, drawX + width * .02f, sy(y) - height * .012f, tickSize, theme.subText) }
            continue
        }
        val x = line.x
        if (x !in xLo..xHi) { continue }
        val px = sx(x)
        val curveTop = curveTopAt(sampled, x, this::sy)
        linePaint.color = theme.markLine
        linePaint.strokeWidth = dp(MARK_LINE_STROKE_DP)
        linePaint.pathEffect = null
        val top = curveTop ?: drawY
        val bottom = axisY
        canvas.drawLine(px, min(top, bottom), px, maxOf(top, bottom), linePaint)
        line.label?.let {
            // 放进绘图区顶部：绘图区上方已经让给图例了，放外面会叠在一起。
            // 夹在绘图区内，贴边的标记标签不会横穿到图片外面。
            val save = canvas.save()
            annotations.labelBounds = RectF(drawX, drawY, drawX + drawW, drawY + drawH)
            annotations.drawSmartText(canvas, it, px, drawY + height * 0.025f, tickSize, theme.subText, alignCenter = true)
            canvas.restoreToCount(save)
            annotations.labelBounds = RectF(0f, 0f, width, height)
        }
    }

    canvas.restoreToCount(markLineSave)
}

internal fun PlotDrawingScope.drawLabelsAndLegend() = with(projection) {
    annotations.labelBounds = plotBounds
    annotations.labelPlacement = LabelPlacement.Point
    spec.series.forEach { series ->
        if (series.style == "marker" && series.points?.size == 1 && series.label.isNotBlank()) {
            val (x, y) = series.points.single()
            if (visiblePoint(x, y)) annotations.drawSmartText(canvas, series.label, sx(x), sy(y), tickSize, theme.text,
                anchorRadius = dp(series.markerSize))
        }
    }
    annotations.labelPlacement = LabelPlacement.Annotation
    spec.markAreas.forEach { area -> area.label?.let {
        annotations.drawSmartText(canvas, it, (sx(area.x0) + sx(area.x1)) / 2, drawY + height * .058f, tickSize, theme.subText, true)
    } }
    spec.shades.forEach { region -> region.label?.let {
        val middle = region.points?.map { p -> p.first }?.average() ?: ((region.x0 ?: xLo) + (region.x1 ?: xHi)) / 2
        annotations.drawSmartText(canvas, it, sx(middle), drawY + height * .085f, tickSize, theme.subText, true)
    } }
    annotations.labelBounds = RectF(0f, 0f, width, height)
    annotations.labelPlacement = LabelPlacement.Fixed

    // ---- 12. 图例：横排在标题下方、绘图区之外 ----
    // 早先画在绘图区内部左上角，会被曲线压住（左右对称的谱线尤其明显）。
    if (hasLegend) for ((rowIndex, row) in legendRows.withIndex()) {
        val legendY = plotY - height * 0.015f - (legendRows.lastIndex - rowIndex) * tickSize * 1.6f
        var xx = plotX
        row.forEach { s ->
            val label = s.label
            if (prettifyPlotLabel(label).isEmpty()) return@forEach
            val swatchW = width * 0.021f
            val itemWidth = (swatchW + annotations.smartTextWidth(label, tickSize) + width * 0.013f).coerceAtMost(plotW)
            val color = plotColor(s.color, s.colorIndex)
            linePaint.color = color
            linePaint.strokeWidth = dp(2f)
            linePaint.pathEffect = lineEffect(s.style)
            if (s.style != "marker") canvas.drawLine(xx, legendY - height * 0.008f, xx + swatchW * 0.78f, legendY - height * 0.008f, linePaint)
            if (s.style == "marker" || s.style == "line_marker") drawMarker(xx + swatchW * .4f, legendY - height * .008f, dp(2.5f), s.markerShape, color)
            linePaint.pathEffect = null
            // 图例项也要夹取：最后一个图例项贴着右边界时不能画出去
            val save = canvas.save()
            annotations.labelBounds = RectF(xx + swatchW * .95f, legendY - tickSize * 1.2f, plotX + plotW, legendY + tickSize * .3f)
            annotations.drawSmartText(canvas, label, xx + swatchW * 0.95f, legendY, tickSize, theme.subText)
            canvas.restoreToCount(save)
            annotations.labelBounds = RectF(0f, 0f, width, height)
            xx += itemWidth
        }
    }
}

/**
 * 求某条竖线在 `x` 处应该画到多高——即**该处曲线的最高点**（画布 y）。
 *
 * 用途：定义域边界（`±B/2`）的实线要正好接住曲线端点，而不是贯穿整个绘图区
 * （参考图的画法）。取「所有序列中最高的一条」，多条曲线时不会被靠后的序列遮住。
 *
 * 找不到（该 x 处没有任何序列的有效点、或全部超出绘图区）时返回 null，
 * 由调用方退化为整段绘制。
 */
private fun curveTopAt(
    sampled: List<List<Pair<Double, Double?>>>,
    x: Double,
    sy: (Double) -> Float,
): Float? {
    var best: Float? = null
    for (pts in sampled) {
        for ((px, py) in pts) {
            if (py == null || !py.isFinite()) continue
            // 找与该 x 最接近的采样点；采样是等距的，容差取相邻点的判定即可
            if (abs(px - x) > CURVE_TOP_X_TOLERANCE) continue
            val y = sy(py)
            if (best == null || y < best) best = y
        }
    }
    return best
}

/** 公式宽度的可信上限（按字号计）：超过这么多 em 说明度量不可信，回落纯文本。 */
private const val MAX_TEX_WIDTH_EM = 40f
/** 标签被夹取到装不下时的省略号。 */
private const val ELLIPSIS = "…"

/**
 * [curveTopAt] 判定「采样点是否落在该竖线上」的 x 容差。
 *
 * 采样是等距的（900 个点在定义域上均分），所以该容差只需略大于一个采样步长
 * 就能稳稳命中边界处的那个端点。定义域跨度为 1 时步长约 0.0011，取 1e-3 量级足够；
 * 取得过大则会把远处的曲线误当成边界点，竖线会被画得过矮。
 */
private const val CURVE_TOP_X_TOLERANCE = 0.02
/** 定义域边界竖线的线宽（dp）。 */
private const val MARK_LINE_STROKE_DP = 1.2f

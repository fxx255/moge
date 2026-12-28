package com.moge.app.ui.figure

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.moge.app.domain.plot.*

internal fun PlotDrawingScope.drawFills() = with(projection) {
    val fillSave = canvas.save()
    canvas.clipRect(plotBounds)
    if (polarClip != null) canvas.clipPath(polarClip)
    drawConstellationCells()
    for (area in spec.markAreas) {
        val region = Path().apply { addRect(sx(area.x0), sy(area.y1 ?: yHi), sx(area.x1), sy(area.y0 ?: yLo), Path.Direction.CW) }
        drawRegion(region, plotColor(area.color, area.colorIndex), area.opacity, area.pattern)
    }
    for (region in spec.shades) {
        val polygons = sampleShadePolygons(region, xLo, xHi, spanY)
        val path = Path().apply {
            for (polygon in polygons) {
                polygon.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(sx(x), sy(y)) else lineTo(sx(x), sy(y)) }
                close()
            }
        }
        drawRegion(path, plotColor(region.color, region.colorIndex), region.opacity, region.pattern)
    }
    spec.series.forEachIndexed { index, series ->
        if (series.fill) {
            fillPaint.color = withAlpha(plotColor(series.color, series.colorIndex), (38 * series.opacity).toInt())
            fillArea(canvas, sampled[index], this::sx, this::sy, sy(0.0).coerceIn(drawY, drawY + drawH),
                originX = polarViewport?.centerX)
        }
    }
    canvas.restoreToCount(fillSave)
}

internal fun PlotDrawingScope.drawCartesianFrame() = with(projection) {
    // ---- 5. 网格 ----
    linePaint.color = theme.grid
    linePaint.strokeWidth = dp(0.8f)
    linePaint.pathEffect = null
    if (spec.x.grid) {
        for (t in xTicks) {
            val px = sx(t)
            canvas.drawLine(px, drawY, px, drawY + drawH, linePaint)
        }
    }
    if (spec.y.grid) {
        for (t in yTicks) {
            val py = sy(t)
            canvas.drawLine(drawX, py, drawX + drawW, py, linePaint)
        }
    }
    // ---- 7. 坐标轴 ----
    // 参照教材频谱插图（用户给出的参考图）的轴样式：
    //   · x 轴是一条**长横线**，向左/右都伸到绘图区之外，右端下方标轴名；
    //   · x=0 处一条**通高竖线**，从绘图区上方一直落到 x 轴（穿过整条曲线）；
    //   · 曲线的定义域端点（±B/2 之类）由 markLine 画成实线竖线，只从 x 轴升到曲线。
    // 这样轴本身就「看得出来是轴」，而不是一段贴着数据的短线。
    linePaint.color = theme.axis
    linePaint.strokeWidth = dp(AXIS_STROKE_DP)
    linePaint.pathEffect = null

    canvas.drawLine(axisLeft, axisY, axisRight, axisY, linePaint)
    canvas.drawLine(yAxisX, yAxisTop, yAxisX, yAxisBottom, linePaint)

    // 轴端箭头：替代原先的「小刻度」——箭头对「这是坐标轴」的表达比一小截刻度
    // 更明确，也是教材插图的通行画法（用户要求「坐标轴头部改成箭头」）。
    //
    // 尺寸一律取**画布宽/高的比例**，绝不能用 dp：画布是物理像素，dp 会随
    // density 放大，在高密度屏上箭头会大得离谱（这是本项目 v1.0.32 的真根因，
    // 内边距与字号都踩过同一个坑）。
    drawAxisArrowX(canvas, axisRight, axisY, linePaint, +1, width, height)
    drawAxisArrowY(canvas, yAxisX, yAxisTop, linePaint, -1, width, height)
    // 轴名贴在**轴的远端**（教材参考图里 `f` 就标在 x 轴右端下方）。
    // 位置取轴末端而不是绘图区中心——居中那个位置留给「轴标题」的语义已废弃，
    // 统一改成端点轴名（见第 9 步的说明）。
    //
    // 与端刻度错开：若两者都紧贴 `axisRight`，轴名会压在端刻度上。
    // 这里把轴名**右移半个字宽**并让它以自身左边缘贴住轴端右侧一点点，
    // 保证「刻度在上、轴名在下且不重叠」。
    if (spec.x.label.isNotEmpty()) {
        val axisNameSize = tickSize * 1.02f
        val w = annotations.smartTextWidth(spec.x.label, axisNameSize)
        val nameX = (axisRight + width * 0.006f)
            .coerceAtMost(width - w - width * 0.004f)
        annotations.drawSmartText(
            canvas,
            spec.x.label,
            nameX,
            axisY + height * 0.030f,
            axisNameSize,
            theme.text,
        )
    }

    // ---- 7b. 断轴标记：有数据被折叠到范围外时，在竖直轴上画「断口」 ----
    // 竖轴的位置可能已经挪到 x=0（见上），断口必须跟着走，否则断口会画在空处。
    if (yRange.foldedHigh) drawAxisBreak(canvas, yAxisX, drawY + dp(9f))
    if (yRange.foldedLow) drawAxisBreak(canvas, yAxisX, drawY + drawH - dp(9f))

    drawTicksAndAxisNames()
}

private fun PlotDrawingScope.drawTicksAndAxisNames() = with(projection) {
    // ---- 8. 刻度与标签 ----
    // 刻度文字夹在**画布**内（它们本来就在绘图区外、贴着轴排布），
    // 但要留出底部/左侧的固定余量，避免被裁掉半个字。
    val tickBottomLimit = height - height * 0.012f
    val tickGap = maxOf(tickSize * .32f, dp(AXIS_STROKE_DP))
    val tickBounds = LabelRect(0f, 0f, width, tickBottomLimit)
    // x 轴：参数化刻度（如 `-f_c-B/2`、`O`、`f_c+B/2`）比纯数字宽得多，
    // 挨着画会糊成一片（用户截图里 `-f_c-B/2-f_cf_c-B/2` 挤在一起就是这个）。
    // 这里按「与上一个标签是否重叠」做一次过滤：放不下就跳过这一个刻度，
    // 宁可少标几个，也不要叠成一团看不清。
    var lastLabelRight = -Float.MAX_VALUE
    val minGap = tickSize * 0.8f
    annotations.labelPlacement = LabelPlacement.Nearby
    for (t in xTicks) {
        val raw = spec.x.tickLabels[t] ?: formatTick(t)
        val w = annotations.smartTextWidth(raw, tickSize)
        val centerX = sx(t)
        val (above, below) = annotations.smartTextExtent(raw, tickSize)
        val box = avoidPlotAxisLines(
            LabelRect(centerX - w / 2, axisY + tickGap, centerX + w / 2, axisY + tickGap + above + below),
            tickBounds, tickGap, verticalAxis = yAxisX, horizontalAxis = axisY,
        )
        if (box.left < lastLabelRight + minGap) continue
        annotations.drawSmartText(
            canvas,
            raw,
            box.left,
            box.top + above,
            tickSize,
            theme.subText,
        )
        lastLabelRight = box.right
    }
    // Keep vertical ticks in the left margin so labels do not crowd the data.
    // Their measured widths were included in the margin plan above.
    val savedBounds = annotations.labelBounds
    annotations.labelBounds = RectF(0f, drawY, (drawX - width * 0.008f).coerceAtLeast(0f), drawY + drawH)
    // y 轴刻度文案的字号已由 planYTickSize 定好：装得下就用基准字号，
    // 装不下先缩字号、必要时绘图区已被右移，**不再出现「只剩三个点」**。
    for ((index, t) in yTicks.withIndex()) {
        val raw = yTickRaws[index]
        val w = annotations.smartTextWidth(raw, tickSizeY)
        val (above, below) = annotations.smartTextExtent(raw, tickSizeY)
        val baseline = sy(t) + tickSizeY * .36f
        val left = drawX - width * Y_TICK_GAP_RATIO - w
        val box = avoidPlotAxisLines(LabelRect(left, baseline - above, left + w, baseline + below),
            LabelRect(annotations.labelBounds.left, annotations.labelBounds.top - above, annotations.labelBounds.right, annotations.labelBounds.bottom + below),
            tickGap, verticalAxis = yAxisX, horizontalAxis = axisY)
        annotations.drawSmartText(
            canvas,
            raw,
            box.left,
            box.top + above,
            tickSizeY,
            theme.subText,
        )
    }
    annotations.labelBounds = savedBounds
    annotations.labelPlacement = LabelPlacement.Fixed

    // ---- 9. 轴标题 ----
    // x 轴名已在第 7 步贴着**轴末端**画好了（参考图的画法），这里不再重复居中绘制，
    // 否则同一串文字会在图上出现两次。
    if (spec.y.label.isNotEmpty()) {
        val withUnit = if (spec.y.unit.isNotEmpty()) "${spec.y.label} (${spec.y.unit})" else spec.y.label
        val nameWidth = annotations.smartTextWidth(withUnit, labelSize)
        // Short variables belong beside the arrow. Descriptive names with units
        // retain the margin layout so they cannot crowd the title or legend.
        val besideArrow = spec.y.unit.isEmpty() && nameWidth <= labelSize * 4 &&
            withUnit.none { it in '\u3400'..'\u9fff' }
        if (besideArrow) {
            val (above, below) = annotations.smartTextExtent(withUnit, labelSize)
            val box = avoidPlotAxisLines(
                LabelRect(yAxisX + tickGap, yAxisTop + tickGap / 4,
                    yAxisX + tickGap + nameWidth, yAxisTop + tickGap / 4 + above + below),
                LabelRect(0f, plotY, width, height), tickGap, verticalAxis = yAxisX,
            )
            annotations.drawSmartText(canvas, withUnit, box.left, box.top + above, labelSize, theme.text)
        } else {
            val axisX = width * 0.018f
            val axisCenterY = drawY + drawH / 2
            // 竖排轴标题：先把文字沿 y 轴的**可用长度**（绘图区高度）当作横向限额，
            // 在未旋转的坐标系里截断，再整体旋转 -90°。
            // 这样不必去推「旋转后坐标 → 原坐标」的映射，逻辑与横排标签完全一致：
            // 用 planLabelLayout 拿到「保留几段、起点在哪」，然后照常绘制即可。
            val save = canvas.save()
            canvas.rotate(-90f, axisX, axisCenterY)
            annotations.labelBounds = RectF(
                axisX - drawH / 2,
                axisCenterY - labelSize,
                axisX + drawH / 2,
                axisCenterY + labelSize,
            )
            annotations.drawSmartText(
                canvas,
                withUnit,
                axisX,
                axisCenterY + labelSize * 0.34f,
                labelSize,
                theme.text,
                alignCenter = true,
            )
            annotations.labelBounds = RectF(0f, 0f, width, height)
            canvas.restoreToCount(save)
        }
    }
}

internal fun PlotDrawingScope.drawSeries() = with(projection) {
    // Lines above axes; points above all lines, including points located exactly on an axis.
    val seriesSave = canvas.save()
    canvas.clipRect(plotBounds)
    if (polarClip != null) canvas.clipPath(polarClip)
    spec.series.forEachIndexed { index, series ->
        if (series.style != "marker") drawPolyline(sampled[index],
            withAlpha(plotColor(series.color, series.colorIndex), (255 * series.opacity).toInt()), series.width, series.style, index)
    }
    drawDecisionEdges()
    canvas.restoreToCount(seriesSave)
    val markerSave = canvas.save()
    // Keep endpoint markers whole; reject out-of-range centers instead of showing folded points.
    canvas.clipRect(drawX - dp(8f), drawY - dp(8f), drawX + drawW + dp(8f), drawY + drawH + dp(8f))
    if (polarClip != null) canvas.clipPath(polarClip)
    spec.series.forEachIndexed { index, series ->
        if (series.style == "marker" || series.style == "line_marker") {
            val color = withAlpha(plotColor(series.color, series.colorIndex), (255 * series.opacity).toInt())
            sampled[index].forEach { (x, y) ->
                if (y != null && y.isFinite() && visiblePoint(x, y))
                    drawMarker(sx(x), sy(y), dp(series.markerSize), series.markerShape, color)
            }
        }
    }
    canvas.restoreToCount(markerSave)
}

/**
 * 断轴标记：两条短斜线（制图惯例符号）画在竖直坐标轴上，表示「轴在此处被折叠，
 * 仍有超出范围的数据被压缩显示」——保证数据不被无声丢弃。
 */
private fun PlotDrawingScope.drawAxisBreak(canvas: Canvas, axisX: Float, y: Float) {
    linePaint.color = theme.axis
    linePaint.strokeWidth = dp(1.2f)
    linePaint.pathEffect = null
    val w = dp(5f)
    val h = dp(4f)
    val gap = dp(2.6f)
    canvas.drawLine(axisX - w, y + h, axisX + w, y - h, linePaint)
    canvas.drawLine(axisX - w, y + h + gap, axisX + w, y - h + gap, linePaint)
}

/**
 * x 轴末端的箭头（两条短斜线构成 `>` 或 `<`）。
 *
 * @param dir `+1` 画成指向右的 `>`（x 轴右端用），`-1` 画成指向左的 `<`。
 * @param canvasW 画布宽（物理像素），箭臂长度按它的比例取。
 *
 * 尺寸全部按**画布宽的比例**给定：0.011 这个值沿用 `docs/prototype/PlotAxisStyles.java`
 * 里在 1000px 宽画布上比过的结果（箭臂约 11px），肉眼刚好、又不至于抢戏。
 * **绝不能改成 dp**——画布是物理像素，dp 会随 density 放大（v1.0.32 真根因）。
 */
private fun drawAxisArrowX(
    canvas: Canvas,
    tipX: Float,
    y: Float,
    paint: Paint,
    dir: Int,
    canvasW: Float,
    canvasH: Float,
) {
    val len = canvasW * AXIS_ARROW_X_LEN_RATIO
    val half = len * AXIS_ARROW_HALF_RATIO
    canvas.drawLine(tipX, y, tipX - len * dir, y - half, paint)
    canvas.drawLine(tipX, y, tipX - len * dir, y + half, paint)
}

/**
 * y 轴末端的箭头（两条短斜线构成 `^` 或 `v`）。
 *
 * @param dir `-1` 画成指向上的 `^`（y 轴顶端用），`+1` 画成指向下的 `v`。
 * @param canvasH 画布高（物理像素），纵向箭臂按它的比例取。
 *
 * 纵向箭臂取**画布高的比例**（横向取宽），保持箭头在长宽比不同的画布上不变形：
 * 绘图区约 1.8:1 偏扁，若纵向也用宽的比例，箭头会被压成扁尖、不像箭头。
 */
private fun drawAxisArrowY(
    canvas: Canvas,
    x: Float,
    tipY: Float,
    paint: Paint,
    dir: Int,
    canvasW: Float,
    canvasH: Float,
) {
    val len = canvasH * AXIS_ARROW_Y_LEN_RATIO
    val half = len * AXIS_ARROW_HALF_RATIO
    canvas.drawLine(x, tipY, x - half, tipY - len * dir, paint)
    canvas.drawLine(x, tipY, x + half, tipY - len * dir, paint)
}

/** 面积填充：按连续段分别闭合到基线。 */
private fun PlotDrawingScope.fillArea(
    canvas: Canvas,
    pts: List<Pair<Double, Double?>>,
    sx: (Double) -> Float,
    sy: (Double) -> Float,
    baseline: Float,
    originX: Float? = null,
) {
    val path = Path()
    var segment = mutableListOf<Pair<Float, Float>>()
    var hasSegment = false

    fun flush() {
        if (segment.size >= 2) {
            path.moveTo(originX ?: segment.first().first, baseline)
            for (p in segment) path.lineTo(p.first, p.second)
            path.lineTo(originX ?: segment.last().first, baseline)
            path.close()
            hasSegment = true
        }
        segment = mutableListOf()
    }

    for ((x, y) in pts) {
        if (y == null || !y.isFinite()) {
            flush()
        } else {
            segment += sx(x) to sy(y)
        }
    }
    flush()
    if (hasSegment) canvas.drawPath(path, fillPaint)
}

/**
 * 坐标轴末端箭头的尺寸（相对**画布**宽/高，绝不能用 dp）。
 *
 * 箭臂长度：横向 0.011 × 画布宽、纵向 0.017 × 画布高。
 * 横向取值沿用 `docs/prototype/PlotAxisStyles.java` 里在 1000px 宽画布上比过的结果；
 * 纵向取 0.017 是为了让**视觉重量与横向相当**——标准画布 993×575 下横箭臂约 10.9px、
 * 纵箭臂约 9.8px，两者肉眼接近。若纵向也按 0.013 取（约 7.5px），y 轴箭头会明显
 * 比 x 轴的瘦一圈，两个箭头看着不成套（`plot-arrow-zoom.png` 里能看到这个差异）。
 *
 * [AXIS_ARROW_HALF_RATIO] 是箭臂张开半角的控制量：`half = len × 0.5`
 * 对应约 26.6° 的张开半角（`atan(0.5) ≈ 26.6°`），是常见的箭头形状。
 * 太大变钝、太小变尖细。
 *
 * 横纵各取**自身方向**的比例：绘图区约 1.8:1 偏扁，若纵向也用宽的比例，箭头会被
 * 压成扁尖、不像箭头。
 */
private const val AXIS_ARROW_X_LEN_RATIO = 0.011f
private const val AXIS_ARROW_Y_LEN_RATIO = 0.017f
private const val AXIS_ARROW_HALF_RATIO = 0.5f

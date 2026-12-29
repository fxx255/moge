package com.moge.app.ui.figure

import com.moge.app.domain.plot.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/** Map in double precision before converting to native Canvas coordinates. */
internal fun projectDistance(value: Double, lower: Double, span: Double, pixels: Float) =
    ((value - lower) / span * pixels).toFloat()

/** Shared samples, margins and transforms for live and exported plots.
 * Android views and graphics objects stay out of the projection math. */
internal class PlotCoordinateProjector(
    source: PlotSpec,
    val width: Float,
    val height: Float,
    smartTextWidth: (String, Float) -> Float,
) {
    val spec = preparePlotSeries(source)
    val polar = spec.polar
    // ---- 1. 采样：表达式与点集在这里汇合，之后只认点集 ----
    val sampled: List<List<Pair<Double, Double?>>> = spec.series.map { s ->
        val xMin = spec.x.min ?: s.points?.minOfOrNull { it.first } ?: -5.0
        val xMax = spec.x.max ?: s.points?.maxOfOrNull { it.first } ?: 5.0
        if (polar != null) samplePolarSeries(s, polar.radiusMax) else sampleSeries(s, xMin, xMax, 900)
    }
    private val allPoints = sampled.flatten()

    // ---- 2. 数据范围 ----
    // x 轴是「定义域」：以模型声明的区间为准，但要保证点集不越出视野。
    // y 轴用 balancedRange：主体完整 + 适当边距 + 极端离群点折叠（见其注释）。
    private val xDataLo = allPoints.minOfOrNull { it.first } ?: -1.0
    private val xDataHi = allPoints.maxOfOrNull { it.first } ?: 1.0
    val radiusMax = polar?.let { polarRadius(allPoints, it) }
    private val xRange = if (radiusMax != null) -radiusMax to radiusMax
        // An axes-only SSE preview has no real samples yet. Do not let a
        // synthetic [-1, 1] widen a declared domain such as 400–800 Hz.
        else if ((allPoints.isEmpty() || spec.x.fixed) && spec.x.min != null && spec.x.max != null)
            spec.x.min to spec.x.max
        else conservativeRange(xDataLo, xDataHi, spec.x.min, spec.x.max)
    val xLo = xRange.first
    val xHi = xRange.second
    val yRange = if (radiusMax != null) AxisRange(-radiusMax, radiusMax)
        else if (spec.y.fixed && spec.y.min != null && spec.y.max != null) AxisRange(spec.y.min, spec.y.max)
        else balancedRange(allPoints.map { it.second }, spec.y.min, spec.y.max)
    val yLo = yRange.lo
    val yHi = yRange.hi
    private val spanX = if (xHi - xLo == 0.0) 1.0 else xHi - xLo
    val spanY = if (yHi - yLo == 0.0) 1.0 else yHi - yLo

    // ---- 3. 布局与坐标变换 ----
    // 边距的比例（相对画布宽/高），而不是固定 dp。
    //
    // 为什么不能用固定 dp：画布尺寸是**物理像素**（PlotImageStore 按屏宽的 92% 取，
    // 典型 993×575），而 dp 会随 density 放大——2.75~3.0 的机器上光是左右内边距
    // 就要吃掉 220~240px、上下再吃掉 300+px，绘图区只剩 ~750×250（约 3:1 的扁条）。
    // 曲线被压成一条线，抛物线之类「要先看清形状」的图完全失真（用户反馈
    // 「画图拉伸的度还是极端，高度和宽度都超出图片」）。改成按画布尺寸取比例后，
    // 绘图区宽高比只由画布比例决定，与 density 无关。
    private val padLeft = width * LEFT_PAD_RATIO
    private val padRight = width * RIGHT_PAD_RATIO
    val hasLegend = spec.legend && spec.voronoi == null
    val titleSize = width * 0.031f
    val labelSize = width * 0.026f
    val tickSize = width * 0.024f
    val legendRows: List<List<Series>> = run {
        val rows = mutableListOf<MutableList<Series>>()
        if (hasLegend) {
            val legendEntries = spec.series.filter { prettifyPlotLabel(it.label).isNotEmpty() }
            val legendAvailable = width - padLeft - padRight
            var used = 0f
            for (series in legendEntries) {
                val item = (width * .034f + smartTextWidth(series.label, tickSize)).coerceAtMost(legendAvailable)
                if (rows.isEmpty() || used + item > legendAvailable) {
                    rows += mutableListOf<Series>()
                    used = 0f
                }
                rows.last() += series
                used += item
            }
        }
        rows
    }
    // 图例改到绘图区上方（标题下面），所以上边距要把它一并算进去
    private val padTop = height *
        ((if (spec.title.isNotEmpty()) TITLE_BAND_RATIO else TOP_PAD_RATIO) +
            (if (hasLegend) LEGEND_BAND_RATIO else 0f)) + (legendRows.size - 1).coerceAtLeast(0) * tickSize * 1.6f
    private val padBottom = height * BOTTOM_PAD_RATIO
    // 字号同样按画布缩放：画布是固定像素尺寸，用 dp 会在高 density 机器上
    // 把标签顶到挤出画面。

    val xTicks = if (polar != null) emptyList() else spec.x.ticks ?: niceTicks(xLo, xHi, 5)
    val yTicks = if (polar != null) emptyList() else spec.y.ticks ?: niceTicks(yLo, yHi, 4)

    // y 轴刻度文案的排版方案：**在确定绘图区位置之前先算**。
    //
    // 为什么必须提前算：左侧留白原本是固定的画布宽 8.2%，参数化刻度文案
    // （如 `$N_0(2\pi f_c)^2$`）排版后远比这宽，收进留白后被截成「…」——
    // 用户看到的就是「左边稳定显示三个点」。这里改成两段式：
    // 1. 先按基准字号量一遍最宽的那条刻度文案；
    // 2. 装得下就沿用基准字号；装不下就**压缩字号**，仍装不下才**加宽左侧留白**。
    // 两条路都能保住完整文案，绝不会退化成省略号。
    // 注意：这里只能用「夹取到画布」量，因为此时绘图区还没定位。
    val yTickRaws = yTicks.map { spec.y.tickLabels[it] ?: formatTick(it) }
    private val yLabelPlan = planYTickSize(
        widths = yTickRaws.map { smartTextWidth(it, tickSize) },
        available = padLeft - width * Y_TICK_GAP_RATIO,
        baseSize = tickSize,
    )
    val tickSizeY = yLabelPlan.textSize
    // 缩字号后仍嫌不够，就把左侧留白放宽到内容需要的宽度（有上限，见其注释）
    private val padLeftExtra = (yLabelPlan.requiredWidth + width * Y_TICK_GAP_RATIO - padLeft)
        .coerceIn(0f, width * LEFT_PAD_EXTRA_MAX_RATIO)
    val plotX = padLeft + padLeftExtra
    val plotY = padTop
    val plotW = width - plotX - padRight
    val plotH = height - padTop - padBottom

    // ---- 3b. 绘图区**内缩**：给曲线四周留出视觉余量 ----
    //
    // 这里要把两件事彻底分开，它们之前被混成了一件：
    //   · **坐标轴范围**（xLo/xHi）—— 语义量。模型显式给的 min/max 是定义域，
    //     必须精确保留，`±B/2` 的刻度与 markLine 才落在正确位置上；
    //   · **绘图区物理边界**（下面这个内缩矩形）—— 纯视觉量。曲线不必顶到边界，
    //     留一圈空隙才看得出形状、也才好看。
    //
    // 早先的做法是把「留余量」做在**范围**上（把范围往外扩 4%），结果定义域被
    // 撑大、`±B/2` 的竖线跑进框内，看起来像曲线越过了定义域边界（用户第二轮反馈）。
    // 改成只外扩范围后，曲线又正好顶死在框线上，既不好看也看不出特征（用户第三轮反馈）。
    // 现在：范围一动不动，只把绘图区**向内缩**——两个诉求同时满足。
    //
    // 注意 [sx]/[sy] 映射的是内缩后的矩形，所以曲线、网格、markLine、markArea
    // 全部自动获得余量；坐标轴画在内缩矩形的边上，刻度仍按真实数值定位。
    private val insetX = plotW * if (polar != null) .08f else if (spec.equalAspect) .04f else PLOT_INSET_X_RATIO
    private val insetY = plotH * if (polar != null) .10f else PLOT_INSET_Y_RATIO
    private val availableW = (plotW - insetX * 2f).coerceAtLeast(1f)
    private val availableH = (plotH - insetY * 2f).coerceAtLeast(1f)
    private val drawSize = if (spec.equalAspect) equalAspectSize(availableW, availableH, spanX, spanY)
        else availableW to availableH
    val drawW = drawSize.first
    val drawH = drawSize.second
    val drawX = plotX + insetX + (availableW - drawW) / 2
    val drawY = plotY + insetY + (availableH - drawH) / 2

    // 坐标变换：绘图区（含内缩余量）定位之后才能定义
    fun sx(x: Double): Float = drawX + projectDistance(x, xLo, spanX, drawW)
    fun sy(y: Double): Float = drawY + drawH - projectDistance(y, yLo, spanY, drawH)
    private val window = DataWindow(xLo, xHi, yLo, yHi)
    val regions = spec.voronoi?.let { decisionRegions(it, window) }
    val decisionEdges = regions?.boundaries.orEmpty()
    fun visiblePoint(x: Double, y: Double) = x in xLo..xHi && y in yLo..yHi &&
        (radiusMax == null || kotlin.math.hypot(x, y) <= radiusMax)

    // x 轴横线：左右各伸出绘图区，伸出量为画布宽的比例。
    // 用外层绘图区（plotX..plotX+plotW）为基准而不是内缩矩形，
    // 这样「轴长度」与内缩比例解耦，调内缩不会连带动到轴长。
    // 默认让横轴穿过数学原点；非负谱/功率图的 y 范围以 0 为下界时，
    // sy(0) 正好落在底边，视觉上仍保持传统的底部横轴。
    // position=bottom 可用于明确要求底部布局的图，origin 在范围包含 0
    // 时强制使用 y=0（范围不含 0 时安全退回底部）。
    private val zeroInsideY = yLo <= 0.0 && 0.0 <= yHi
    val axisY = when (spec.x.position) {
        "bottom" -> drawY + drawH
        "origin", "auto" -> if (zeroInsideY) sy(0.0) else drawY + drawH
        else -> if (zeroInsideY) sy(0.0) else drawY + drawH
    }
    val axisLeft = plotX - width * AXIS_OVERHANG_L_RATIO
    val axisRight = plotX + plotW + width * AXIS_OVERHANG_R_RATIO

    // y 轴竖线：画在绘图区左边（含内缩），上下都略伸出。
    // 注意这里只画 x=0 那一根通高竖线当 y 轴**是错的**：坐标系原点不一定在
    // x 范围内（如 y=1/x 的窗口、y=2^x 只有正值）。所以分两种：
    //   · 0 落在 x 范围内 ⇒ 竖线画在 x=0（真正的 y 轴，参考图的情形）；
    //   · 否则 ⇒ 竖线仍画在绘图区左边，退化成「左边界轴线」。
    private val zeroInsideX = xLo <= 0.0 && 0.0 <= xHi
    val yAxisX = if (zeroInsideX) sx(0.0) else drawX
    // 竖线顶端伸到绘图区之上（参考图里竖向轴线明显高过曲线顶端）
    // 延伸线只能占用绘图区内的留白，不能穿过标题/图例或把箭头画到画布外。
    val yAxisTop = maxOf(plotY, drawY - plotH * AXIS_VERT_OVERHANG_RATIO)
    // 纵轴必须贯穿横轴下方的负半轴；横轴移到原点后不能仍只画到
    // axisY 附近，否则 y<0 的数据会落在没有纵轴的半幅区域。
    val yAxisBottom = drawY + drawH + height * AXIS_VERT_BELOW_RATIO
    val polarViewport = radiusMax?.let { PolarViewport(sx(0.0), sy(0.0), drawW / 2, it) }
}

internal fun formatTick(v: Double): String = when {
    abs(v - v.toLong()) < 1e-9 -> v.toLong().toString()
    abs(v) < 1e-3 -> String.format(Locale.ROOT, "%.2e", v)
    abs(v) >= 10000 -> String.format(Locale.ROOT, "%.0f", v)
    else -> String.format(Locale.ROOT, "%.4f", v).trimEnd('0').trimEnd('.').ifEmpty { "0" }
}

/**
 * 布局比例（相对**画布**宽/高）。
 *
 * 这些值取代了原先的固定 dp——画布尺寸来自物理像素，dp 会随 density 放大，
 * 在高密度屏上会把绘图区压成扁条（详见 `drawAll` 里的注释）。
 * 取值参照常见出版物的图表比例：左右总计约 10% 宽、底部约 12% 高，
 * 让绘图区稳定落在 1.5~1.8 : 1，既能看清抛物线的弯曲、也不至于把横向刻度挤掉。
 */
private const val LEFT_PAD_RATIO = 0.082f
// 右侧留白取与左侧对称的 8.2%：这样两条轴外侧的空白一致，曲线天然居中。
// 该值同时要容纳「x 轴伸出绘图区」的部分（AXIS_OVERHANG_R_RATIO=0.030）
// 与轴名（如 `f`，约 3.5%），8.2% 有富余，不会把轴或轴名挤到画布外。
private const val RIGHT_PAD_RATIO = 0.082f
private const val TOP_PAD_RATIO = 0.055f
private const val TITLE_BAND_RATIO = 0.085f
private const val LEGEND_BAND_RATIO = 0.048f
private const val BOTTOM_PAD_RATIO = 0.125f

/** 刻度文案与坐标轴之间的横向间隙（相对画布宽）。 */
internal const val Y_TICK_GAP_RATIO = 0.010f

/**
 * 绘图区内缩比例（相对绘图区自身宽/高）：曲线四周的**视觉余量**。
 *
 * 这是「留余量」的正确落点 —— 它改的是**画在哪**，而不是**范围是多少**：
 * 坐标轴范围仍严格等于定义域（刻度 `±B/2` 位置精确），但曲线的首末点与
 * 上下极值都不会顶到框线上，与轴之间留出一圈空隙。
 *
 * **横向取值沿革（用户四轮反馈收敛而来）**：
 * 1. 0% —— 曲线顶死在框线角上，「既不直观也看不出曲线特征、也不美观」；
 * 2. 5% —— 曲线仍占 90% 宽，用户仍反馈「曲线占满整个画出的横坐标范围」；
 * 3. 15% —— 曲线占绘图区 70%，用户认可但仍嫌「轴不明显」；
 * 4. **23.68%** —— 用户给出教材参考图（频谱插图）并明确「图像比例向它看齐」。
 *    对参考图做像素级测量后得到：**数据只占图宽 44.0%**，左右留白各约 28%。
 *
 * ⚠️ **这个值不能凭「内缩 = 1 - 44%」直接取 0.28**——基准不同：
 * 内缩是相对**绘图区**（已扣掉左右留白），而 44% 是相对**画布**。真正的公式是
 * ```
 * drawW = 画布宽 × (1 - LEFT_PAD - RIGHT_PAD) × (1 - 2×本文)
 * ```
 * 在左右留白都取 8.2% 的前提下，解 `drawW = 0.44 × 画布宽` 得本文 = **0.2368**。
 * 两侧留白对称则曲线自然居中（本值 + 对称留白 ⇒ 左右间距各 28%，零偏差）。
 *
 * 若改成别的留白，必须用上式重解，否则曲线会偏到一边（实测 8.2%/7.5% 时
 * 数据只占 37.1%、左右间距差 9.8px）。
 *
 * **纵向取 3%**：参考图里曲线两端几乎顶到标题下方，纵向余量远小于横向。
 * 早先取 7% 时曲线被压得偏扁，与参考图的「高瘦」观感不符。
 */
private const val PLOT_INSET_X_RATIO = 0.2368f
private const val PLOT_INSET_Y_RATIO = 0.03f

/** y 轴靠缩字号仍不够时，左侧留白最多再额外加宽的画布宽比例。 */
private const val LEFT_PAD_EXTRA_MAX_RATIO = 0.10f

/** y 轴刻度文案允许缩到的最小字号（相对基准字号）。再小就放弃缩字、改加宽留白。 */
internal const val Y_TICK_MIN_SIZE_SCALE = 0.62f
/**
 * x 轴横线左右**伸出绘图区**的量（相对画布宽）。
 *
 * 教材参考图的 x 轴是一条明显长于数据范围的长横线，右端还要留出轴名（如 `f`）的位置。
 * 左 5% / 右 7.5% 是照参考图实测的（轴左端在图宽 5%、右端在 92.5%）反推得来。
 * 注意右侧伸出量必须 ≤ `RIGHT_PAD_RATIO`，否则轴会画到画布外。
 */
private const val AXIS_OVERHANG_L_RATIO = 0.012f
private const val AXIS_OVERHANG_R_RATIO = 0.030f

/** y 轴竖线顶端**伸出绘图区上方**的量（相对绘图区高）。参考图里竖线明显高过曲线顶端。 */
private const val AXIS_VERT_OVERHANG_RATIO = 0.10f

/** y 轴竖线底端**穿过 x 轴**往下伸的量（相对画布高）。让两轴相交处有个出头，更像坐标轴。 */
private const val AXIS_VERT_BELOW_RATIO = 0.012f

/**
 * y 轴刻度文案的排版方案。
 *
 * 背景：y 轴的参数化刻度（`$N_0(2\pi f_c)^2$`）比纯数字宽得多，而左侧留白是按
 * 画布宽固定取比例的。以前的做法是「留白装不下就截断加省略号」，
 * 于是那条长文案只剩一个「…」，用户看到的是「左边稳定显示三个点」
 * （三个点正是中文省略号 … 的视觉形态）。
 *
 * 这里改成优先**缩字号**：只要缩到 [Y_TICK_MIN_SIZE_SCALE] 以上能装下，就用缩小的字号
 * 完整绘制；字号缩到下限仍装不下时，才返回所需的额外留白宽度，由调用方把绘图区右移。
 * 两条路结果都是**完整文案**，省略号不再是常态。
 *
 * @param widths   各刻度文案在 [baseSize] 下的测量宽度（取最大值作为约束）
 * @param available 当前可供 y 轴文案使用的宽度（左侧留白减去与轴的间隙）
 * @param baseSize 基准字号
 * @return 实际可用字号与「完整显示所需的总宽度」
 */
internal fun planYTickSize(
    widths: List<Float>,
    available: Float,
    baseSize: Float,
): YTickSizePlan {
    val widest = widths.filter { it.isFinite() && it > 0f }.maxOrNull() ?: 0f
    if (widest <= 0f || baseSize <= 0f) return YTickSizePlan(baseSize, 0f)
    if (available <= 0f) return YTickSizePlan(baseSize, widest)

    if (widest <= available) return YTickSizePlan(baseSize, widest)

    // 按宽度线性缩字号（字号与文本宽度近似成正比，够用且可预期）
    val scaled = baseSize * (available / widest)
    val minSize = baseSize * Y_TICK_MIN_SIZE_SCALE
    return if (scaled >= minSize) {
        YTickSizePlan(scaled, widest * (scaled / baseSize))
    } else {
        // 缩到下限仍不够 ⇒ 改用加宽留白，字号保持下限（此时缩放已到极限）
        YTickSizePlan(minSize, widest * (minSize / baseSize))
    }
}

/** [planYTickSize] 的结果：实际字号 + 该字号下最宽文案的宽度。 */
internal data class YTickSizePlan(val textSize: Float, val requiredWidth: Float)

/**
 * 坐标范围（可带折叠标记）。
 *
 * [foldedLow]/[foldedHigh] 为 true 表示该侧有数据落在范围之外、被**折叠**到边界：
 * 曲线在边界处被裁断，并在轴上画出断轴标记，提示「这里还有数据，只是被压缩显示」。
 */
internal data class AxisRange(
    val lo: Double,
    val hi: Double,
    val foldedLow: Boolean = false,
    val foldedHigh: Boolean = false,
)

/**
 * 平衡的坐标范围：**主体数据完整显示 + 适当边距 + 极端离群点折叠**。
 *
 * 背景：早先「模型给什么范围就用什么范围」会让曲线极值贴框（谷底压在坐标轴底线上）；
 * 而改成「必须覆盖全部数据」又走到另一个极端——个别离群点会把主体曲线压成一条线。
 * 现在折中（[fenceFactor] 为 Tukey 围栏系数）：
 * 1. 用 **Tukey 规则**识别离群点：`Q1 - k·IQR` / `Q3 + k·IQR` 之外的点才算离群；
 *    **没有离群点时主体 = 全量数据**（不像分位数那样把正常的极值也裁掉）；
 * 2. 模型显式给的范围优先，但**至少要覆盖主体范围**（否则视为把主体裁掉，会扩展它）；
 * 3. 最后统一加 [marginRatio] 边距，保证曲线不贴框线；
 * 4. 落在最终范围外的数据**不撑大坐标轴**，而是折叠到边界（由调用方裁剪 + 画断轴标记）。
 */
internal fun balancedRange(
    values: List<Double?>,
    specLo: Double?,
    specHi: Double?,
    marginRatio: Double = 0.06,
    fenceFactor: Double = 1.5,
): AxisRange {
    val finite = values.filter { it != null && it.isFinite() }.map { it!! }.sorted()
    if (finite.isEmpty()) return AxisRange(specLo ?: -1.0, specHi ?: 1.0)

    val dataLo = finite.first()
    val dataHi = finite.last()
    // Tukey 围栏：IQR 为 0（大量重复值，如阶梯/常数）时不裁剪，直接用完整范围
    val q1 = quantile(finite, 0.25)
    val q3 = quantile(finite, 0.75)
    val iqr = q3 - q1
    val lowerFence = q1 - fenceFactor * iqr
    val upperFence = q3 + fenceFactor * iqr
    val coreLo = finite.firstOrNull { it >= lowerFence } ?: dataLo
    val coreHi = finite.lastOrNull { it <= upperFence } ?: dataHi
    val (useLo, useHi) = if (iqr <= 0.0 || coreHi <= coreLo) dataLo to dataHi else coreLo to coreHi

    // 对非负图，0 是有语义的基线，不是普通数据点。带外频谱常用显式 y.min=0，
    // 也可能通过 points 把 y=0 的零谱段画出来；如果继续给主体下方加边距，
    // 零谱段就会浮在横轴上方（横轴当前位于绘图区底边）。只有确认数据没有实质
    // 负值时才启用此规则，含正负值的波形仍按正常范围留白。
    val hasZeroBaseline = useLo >= -1e-12 &&
        (specLo?.let { abs(it) <= 1e-12 } == true || abs(dataLo) <= 1e-12)

    var lo = specLo ?: useLo
    var hi = specHi ?: useHi
    // 模型范围不能裁掉主体（极少数情况下它给的窗口会把主要特征切掉）
    if (lo > useLo) lo = useLo
    if (hi < useHi) hi = useHi

    if (hi - lo <= 0.0) {
        val pad = (abs(lo) + 1.0) * 0.1
        lo -= pad
        hi += pad
    }
    // 边距按**主体范围**四周留白：极端点被折叠时，贴框的必须是「主体的边缘」而不是
    // 离群点，所以用主体跨度算边距、并且只做外扩（minOf/maxOf）——模型给的更宽窗口不会被缩掉。
    val coreMargin = ((useHi - useLo).takeIf { it > 0.0 } ?: 0.0) * marginRatio
    if (coreMargin > 0.0) {
        lo = minOf(lo, useLo - coreMargin)
        hi = maxOf(hi, useHi + coreMargin)
    }
    if (hasZeroBaseline) lo = 0.0
    return AxisRange(lo, hi, foldedLow = dataLo < lo, foldedHigh = dataHi > hi)
}

/** 线性插值分位数（[sorted] 必须已升序）。 */
private fun quantile(sorted: List<Double>, p: Double): Double {
    if (sorted.isEmpty()) return 0.0
    val idx = (sorted.size - 1) * p.coerceIn(0.0, 1.0)
    val lower = idx.toInt()
    val upper = (lower + 1).coerceAtMost(sorted.lastIndex)
    val frac = idx - lower
    return sorted[lower] + (sorted[upper] - sorted[lower]) * frac
}

/**
 * x 轴（定义域）的坐标范围。
 *
 * 优先级（**模型显式声明的区间永远不被外扩**）：
 * 1. 模型给了 min/max ⇒ **原样采用**。这不是「视野」而是**定义域**：频谱题里
 *    `±B/2` 就是曲线的存在区间，外扩会让曲线看起来越过了自己的定义域边界
 *    （用户反馈「曲线稳定溢出该有的 -B/2 到 B/2 之间」）。
 *    留白在这里是有害的：外扩后 `±B/2` 的 markLine 竖线落进绘图区内部，
 *    曲线自然「穿过」了本该终止的那条线。
 * 2. 模型没给 ⇒ 用数据范围，**两端各留 [marginRatio] 边距**。
 *    这时若不留白，曲线首末点必然压在绘图区左右边框上，看起来像整张图被切断
 *    （用户反馈「左右看上去还是截断的」）——但那是「自动推断范围」的问题，
 *    应该在推断侧解决，而不是去改模型显式给的定义域。
 *
 * 单独的 min 或 max 只对缺的那一侧做推断 + 留白。
 */
internal fun conservativeRange(
    dataLo: Double,
    dataHi: Double,
    specLo: Double?,
    specHi: Double?,
    marginRatio: Double = X_MARGIN_RATIO,
): Pair<Double, Double> {
    var lo = minOf(specLo ?: dataLo, dataLo)
    var hi = maxOf(specHi ?: dataHi, dataHi)

    // 模型显式声明了**合法且能覆盖数据**的区间 ⇒ 这是定义域，原样返回。
    // 采样本就在该区间内，所以点集不会越出；曲线终止在两端正是我们想要的
    // （用户反馈「曲线稳定溢出该有的 -B/2 到 B/2 之间」就是被外扩害的）。
    //
    // 但定义域**不能裁掉数据**：模型偶尔会给一个比实际曲线更窄的窗口，
    // 这时必须扩展到覆盖数据（否则曲线被无声截断），也就退回到下面带留白的推断分支。
    val specCoversData = specLo != null && specHi != null &&
        specHi > specLo && specLo <= dataLo + CARET_EPS && specHi >= dataHi - CARET_EPS
    if (specCoversData) return specLo!! to specHi!!

    val span = hi - lo
    if (span <= 0.0 || !span.isFinite()) return lo to hi
    val pad = span * marginRatio
    val eps = span * 1e-6
    // 只给**推断出来的那一侧**留白：模型给了边界、且该边界没被数据推翻的那侧要保持精确
    if ((specLo == null || specLo > dataLo) && dataLo <= lo + eps) lo -= pad
    if ((specHi == null || specHi < dataHi) && dataHi >= hi - eps) hi += pad
    return lo to hi
}

/** 判断「模型给的边界是否已覆盖数据」时的容差（相对跨度），吸收浮点与采样步长的误差。 */
private const val CARET_EPS = 1e-9

/** x 轴两端的最小留白比例（相对横轴跨度）。 */
internal const val X_MARGIN_RATIO = 0.04

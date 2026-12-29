package com.moge.app.ui.figure

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.ColorUtils
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.isEngineering
import com.moge.app.imaging.FigurePaper

/**
 * 结构化参数 → 位图（Android Canvas 版）。
 *
 * 与 PC 上用 Java2D 验证过的版本是同一套绘制流程，差别只在绘图 API：
 * BufferedImage→Bitmap、Graphics2D→Canvas、Path2D→Path、Font→Paint。
 * domain 层的模型、刻度算法、表达式采样、坐标变换全部原样复用。
 *
 * 所有尺寸按 density 缩放，保证不同屏幕观感一致。
 */
class PlotBitmapRenderer(
    private val density: Float,
    private val theme: Theme = Theme(),
) {

    data class Theme(
        val background: Int = 0xFF1C1C1E.toInt(),
        val text: Int = 0xFFC9C9CE.toInt(),
        val subText: Int = 0xFF8E8E93.toInt(),
        // 坐标轴线：明显比网格亮（网格 0x2B2B2F、刻度文案 0x8E8E93）。
        // 提到接近刻度文案的亮度是为了满足「图中要有更明显的 xy 坐标轴」——
        // 早先与网格同档，轴在深色背景上几乎看不见（用户反馈）。
        val axis: Int = 0xFFA8A8B0.toInt(),
        val grid: Int = 0xFF2B2B2F.toInt(),
        val markLine: Int = 0xFF6A6A70.toInt(),
        val markArea: Int = 0x1FFFC857,
        val seriesColors: List<Int> = listOf(
            0xFF5AA9FF.toInt(),
            0xFFFFC857.toInt(),
            0xFF3DDC97.toInt(),
            0xFFFF7EB6.toInt(),
            0xFFB28DFF.toInt(),
            0xFFFF8A65.toInt(),
            0xFF4DDDE0.toInt(),
            0xFFE5E879.toInt(),
            0xFFD2A679.toInt(),
            0xFFF06F78.toInt(),
            0xFF9AC8FF.toInt(),
            0xFFC4CFD9.toInt(),
        ),
        val dark: Boolean = true,
    ) {
        companion object {
            /** 深色（黑板）主题：原版笔色，底色换成黑板卡片色，贴在板面上不显突兀。 */
            val DARK = Theme(background = FigurePaper.DARK.background, grid = 0xFF33443C.toInt())

            /**
             * 浅色（方格本）主题：白底上用更深、饱和度更高的笔色，
             * 保证细线与浅色填充（38/255 透明度）在白纸上仍看得清。
             */
            val LIGHT = Theme(
                background = FigurePaper.LIGHT.background,
                dark = false,
                text = 0xFF1A1B1E.toInt(),
                subText = 0xFF5F6570.toInt(),
                axis = 0xFF3A3F47.toInt(),
                grid = 0xFFE3E7EC.toInt(),
                markLine = 0xFF9097A0.toInt(),
                markArea = 0x1F1F3A8A,
                seriesColors = listOf(
                    0xFF1F5FD1.toInt(),
                    0xFFD9362B.toInt(),
                    0xFF138A4F.toInt(),
                    0xFFC2185B.toInt(),
                    0xFF6A3FC4.toInt(),
                    0xFFE06A00.toInt(),
                    0xFF00838F.toInt(),
                    0xFF8A7A00.toInt(),
                    0xFF8D5524.toInt(),
                    0xFFB71C3C.toInt(),
                    0xFF4F8BE8.toInt(),
                    0xFF5A6675.toInt(),
                ),
            )

            /** Keep series colors stable: the answer may refer to a curve by color. */
            fun forPaper(paper: FigurePaper): Theme {
                val base = if (paper.dark) DARK else LIGHT
                if (paper.isClassic) return base
                fun line(strength: Float) = ColorUtils.blendARGB(paper.background, paper.ink, strength)
                return base.copy(
                    background = paper.background, text = paper.ink, subText = paper.muted,
                    axis = line(if (paper.enhanced) .94f else .77f),
                    grid = line(if (paper.enhanced) .22f else .11f),
                    markLine = line(if (paper.enhanced) .72f else .51f),
                )
            }
        }
    }

    private val annotations = PlotAnnotationPainter(density, theme)
    internal val labelPlacements get() = annotations.labelPlacements

    fun render(spec: PlotSpec, widthPx: Int, heightPx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(theme.background)
        drawAll(canvas, spec, widthPx.toFloat(), heightPx.toFloat())
        return bitmap
    }

    /** 绘制入口（internal 便于测试注入记录型 Canvas 校验定位）。 */
    internal fun drawAll(canvas: Canvas, source: PlotSpec, width: Float, height: Float) {
        if (source.isEngineering) {
            engineeringScene(source, theme).draw(canvas, width, height) { 1f }
            return
        }
        annotations.begin(width, height)
        val projection = PlotCoordinateProjector(source, width, height, annotations::smartTextWidth)
        with(PlotDrawingScope(canvas, projection, density, theme, annotations)) {
            drawFills()
            if (projection.polar != null) drawPolarFrame() else drawCartesianFrame()
            drawTitleAndGuides()
            drawSeries()
            drawLabelsAndLegend()
            annotations.finish(canvas, projection, linePaint)
        }
    }
}

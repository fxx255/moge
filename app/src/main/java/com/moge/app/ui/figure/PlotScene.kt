package com.moge.app.ui.figure

import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.isEngineering
import com.moge.app.domain.plot.plotHeight
import com.moge.app.ui.figure.FigureScene.Phase

/** Same projection, clipping, lettering and paints as the full-resolution image. */
internal fun plotScene(
    spec: PlotSpec, widthPx: Int, density: Float, theme: PlotBitmapRenderer.Theme,
): FigureScene {
    if (spec.isEngineering) return engineeringScene(spec, theme)
    val width = widthPx.toFloat()
    val height = spec.plotHeight(widthPx).toFloat()
    val labels = PlotAnnotationPainter(density, theme)
    labels.begin(width, height)
    val projection = PlotCoordinateProjector(spec, width, height, labels::smartTextWidth)
    val recorder = FigureSceneBuilder(width, height, theme.background)
    with(recorder) {
        if (spec.markAreas.isNotEmpty() || spec.shades.isNotEmpty() || spec.voronoi != null ||
            spec.series.any { it.fill }) {
            layer("fills", Phase.FILL) {
                PlotDrawingScope(it, projection, density, theme, labels).drawFills()
            }
        }
        layer("axes", Phase.FRAME) {
            with(PlotDrawingScope(it, projection, density, theme, labels)) {
                if (projection.polar != null) drawPolarFrame() else drawCartesianFrame()
                drawTitleAndGuides()
            }
        }
        // drawSeries records the individual paths before committing the marker plate.
        layer("markers:" + spec.series.count { it.style.contains("marker") }, Phase.LABEL) {
            PlotDrawingScope(it, projection, density, theme, labels, recorder).drawSeries()
        }
        layer("lettering:" + spec.series.count { it.label.isNotBlank() }, Phase.LABEL) {
            with(PlotDrawingScope(it, projection, density, theme, labels)) {
                drawLabelsAndLegend()
                labels.finish(canvas, projection, linePaint)
            }
        }
    }
    return recorder.build()
}

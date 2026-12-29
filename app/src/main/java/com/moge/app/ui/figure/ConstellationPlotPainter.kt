package com.moge.app.ui.figure

import android.graphics.Path
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.Series

/** Voronoi sites participate in the same range and label plan as explicit markers. */
internal fun preparePlotSeries(source: PlotSpec): PlotSpec {
    val markers = solidScatterHighlights(source)
    val geometry = markers.voronoi
        ?: return if (markers.polar != null) markers.copy(equalAspect = true) else markers
    val sites = geometry.sites.mapIndexed { index, site ->
        Series(
            label = site.label,
            points = listOf(site.x to site.y),
            style = "marker",
            colorIndex = geometry.colorIndex(index),
        )
    }
    return markers.copy(equalAspect = true, series = markers.series + sites)
}

internal fun PlotDrawingScope.drawConstellationCells() = with(projection) {
    val geometry = spec.voronoi ?: return@with
    val cells = regions?.cells.orEmpty()
    val multiple = cells.size > 1
    for (cell in cells) {
        val path = Path().apply {
            cell.polygon.forEachIndexed { index, point ->
                if (index == 0) moveTo(sx(point.first), sy(point.second))
                else lineTo(sx(point.first), sy(point.second))
            }
            close()
        }
        drawRegion(
            path, plotColor(null, geometry.colorIndex(cell.siteIndex)),
            if (multiple) .12 else .16, if (multiple) "solid" else "hatched",
        )
    }
}

internal fun PlotDrawingScope.drawDecisionEdges() = with(projection) {
    val geometry = spec.voronoi ?: return@with
    val cells = regions?.cells.orEmpty()
    val color = cells.singleOrNull()?.let { plotColor(null, geometry.colorIndex(it.siteIndex)) } ?: theme.axis
    decisionEdges.forEachIndexed { index, edge ->
        drawPolyline(edge, color, 1.5f, "dashed", index, boundary = true)
    }
}

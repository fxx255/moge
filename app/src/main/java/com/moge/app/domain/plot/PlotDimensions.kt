package com.moge.app.domain.plot

/** Choose the same logical viewport for streamed ink and the stored PNG,
 * regardless of portrait/landscape. */
internal fun plotWidth(shortSidePx: Int) = (shortSidePx * .92f).toInt().coerceIn(600, 1600)

internal fun PlotSpec.plotHeight(width: Int): Int {
    val ratio = if (equalAspect || voronoi != null || polar != null) .82f else .66f
    return (width * ratio).toInt()
}

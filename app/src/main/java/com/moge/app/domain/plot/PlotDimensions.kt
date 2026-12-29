package com.moge.app.domain.plot

/** Choose the same logical viewport for streamed ink and the stored PNG,
 * regardless of portrait/landscape. */
internal fun plotWidth(shortSidePx: Int) = (shortSidePx * .92f).toInt().coerceIn(600, 1600)

internal fun PlotSpec.plotHeight(width: Int): Int {
    return (width * plotRatio()).toInt()
}

internal fun PlotSpec.plotRatio(): Float = when {
    poleZero != null -> .84f
    bode != null -> .94f
    timing != null -> (.29f + timing.signals.size * .108f).coerceIn(.51f, 1.37f) + timing.markerKeyHeight / 1000f
    equalAspect || voronoi != null || polar != null -> .82f
    else -> .66f
}

/** Reserve a two-column key on the 1000-unit timing canvas when adjacent
 * markers cannot carry readable text. The space must match in PNG and live ink. */
internal const val MARKER_ROW_HEIGHT = 52f
internal val TimingSpec.markerKeyHeight: Float
    get() {
        if (markers.isEmpty() || signals.isEmpty()) return 0f
        val crowded = markers.any { it.label.length > 7 } ||
            markers.sortedBy { it.index }.zipWithNext().any { (a, b) ->
                (b.index - a.index) * 767f < steps * (maxOf(a.label.length, b.label.length) * 16 + 10)
            }
        return if (crowded) ((markers.size + 1) / 2) * MARKER_ROW_HEIGHT else 0f
    }

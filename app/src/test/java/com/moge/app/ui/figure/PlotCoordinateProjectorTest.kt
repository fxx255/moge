package com.moge.app.ui.figure

import com.moge.app.domain.plot.Axis
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.PolarAxes
import com.moge.app.domain.plot.Series
import org.junit.Assert.*
import org.junit.Test

class PlotCoordinateProjectorTest {
    private fun project(plot: PlotSpec) = PlotCoordinateProjector(plot, 1000f, 600f) { label, size ->
        label.length * size * .5f
    }

    @Test fun explicitDomainAndZeroAxesRemainAlignedWhenSeriesArrive() {
        val spec = PlotSpec(x = Axis(min = -3.0, max = 3.0), y = Axis(min = -2.0, max = 2.0))
        val empty = project(spec)
        val line = project(spec.copy(series = listOf(Series(expr = "sin(x)"))))
        assertEquals(line.sx(0.0), line.yAxisX, .001f)
        assertEquals(line.sy(0.0), line.axisY, .001f)
        assertEquals(empty.sx(1.0), line.sx(1.0), .001f)
        assertEquals(line.drawX, line.sx(-3.0), .001f)
        assertEquals(line.drawX + line.drawW, line.sx(3.0), .001f)
    }

    @Test fun polarMarkersAreClippedToTheCircleRatherThanItsBoundingBox() {
        val polar = project(PlotSpec(polar = PolarAxes(radiusMax = 2.0), series = listOf(Series(expr = "1"))))
        assertTrue(polar.visiblePoint(0.0, -2.0))
        assertFalse(polar.visiblePoint(1.9, 1.9))
        assertEquals(polar.sx(1.0) - polar.sx(0.0), polar.sy(0.0) - polar.sy(1.0), .001f)
    }
}

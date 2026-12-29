package com.moge.app.domain.plot

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt
import kotlinx.serialization.json.Json

class EngineeringPlotsTest {
    private val ledger = Json { encodeDefaults = true }
    @Test fun complexPlaneBoundariesAreOpenAndCoincidentPolesRemainDistinct() {
        val roots = listOf(listOf(.3, .4), listOf(.3, .4), listOf(1.0, 0.0))
        val ring = PoleZeroSpec("z", poles = roots, roc = ConvergenceRegion(.5, 1.0))
        ring.validate()
        assertEquals(3, ring.poles.size)
        assertThrows(IllegalArgumentException::class.java) {
            PlotSpec(poleZero = ring, x = Axis(min = -.00001, max = .00001)).validateEngineering()
        }
        assertTrue(ring.extent() > 1.0)
        ring.copy(domain = "s", roc = ConvergenceRegion(max = .3)).validate()
        ring.copy(domain = "s", roc = ConvergenceRegion(min = 1.0)).validate()
        assertThrows(IllegalArgumentException::class.java) { ring.copy(roc = ConvergenceRegion(.49, 1.0)).validate() }
        assertThrows(IllegalArgumentException::class.java) { ring.copy(roc = ConvergenceRegion(-.5, .5)).validate() }
        assertThrows(IllegalArgumentException::class.java) { ring.copy(poles = listOf(listOf(.4))).validate() }
        assertThrows(IllegalArgumentException::class.java) { ring.copy(poles = List(65) { roots.first() }).validate() }
    }

    @Test fun firstOrderResponseHasExactBreakAndIndependentAsymptote() {
        val model = BodeSpec(gainDb = 20.0, poles = listOf(10.0))
        val x = Axis(min = .1, max = 1000.0)
        model.validate(x)
        val points = model.points(x)
        assertEquals(.1, points.first().frequency, 0.0)
        assertEquals(1000.0, points.last().frequency, 0.0)
        val knee = points.single { it.frequency == 10.0 }
        assertEquals(16.98970004336, knee.gainDb, 1e-8)
        assertEquals(-45.0, knee.degrees, 1e-9)
        assertTrue(points.zipWithNext().all { (a, b) -> a.frequency < b.frequency && a.gainDb > b.gainDb })
        assertEquals(20.0, model.asymptote(10.0), 1e-9)
        assertEquals(0.0, model.asymptote(100.0), 1e-9)
        assertEquals(0.0, model.slopeAt(1.0)!!, 0.0)
        assertEquals(-20.0, model.slopeAt(100.0)!!, 0.0)
        val compound = model.copy(originOrder = -1, poles = listOf(10.0, 10.0), zeros = listOf(100.0))
        assertEquals(-180.0, compound.copy(zeros = emptyList()).at(10.0).degrees, 1e-6)
        assertEquals(-60.0, compound.slopeAt(30.0)!!, 0.0)
        assertEquals(-40.0, compound.slopeAt(300.0)!!, 0.0)
        assertEquals(-360.0, compound.copy(inverting = true, zeros = emptyList()).at(10.0).degrees, 1e-6)
    }

    @Test fun measuredSamplesAreNotRecalculatedOrWrapped() {
        val rows = listOf(listOf(.1, 10.0, -60.0), listOf(1.0, 9.0, -180.0), listOf(10.0, 6.0, -305.0))
        val measured = BodeSpec("Hz", samples = rows, breaks = listOf(1.0), slopes = listOf(0.0, -40.0))
        measured.validate(Axis())
        assertEquals(.1 to 10.0, measured.range(Axis()))
        assertEquals(-305.0, measured.points(Axis()).last().degrees, 0.0)
        assertEquals(-40.0, measured.slopeAt(sqrt(10.0))!!, 0.0)
        assertNull(measured.copy(slopes = emptyList()).slopeAt(1.0))
        val zoom = measured.points(Axis(min = sqrt(10.0), max = 5.0))
        assertEquals(2, zoom.size)
        assertEquals(-242.5, zoom.first().degrees, 1e-9)
        assertEquals(7.5, zoom.first().gainDb, 1e-9)
        assertEquals(5.0, zoom.last().frequency, 0.0)
        for (bad in listOf(measured.copy(poles = listOf(1.0)), measured.copy(samples = rows.reversed()),
            measured.copy(samples = listOf(rows[0], rows[0])), measured.copy(breaks = listOf(10.0)),
            measured.copy(slopes = listOf(-20.0)), BodeSpec(poles = listOf(0.0)), BodeSpec())) {
            assertThrows(IllegalArgumentException::class.java) { bad.validate(Axis()) }
        }
    }

    @Test fun busHoldsAndMarkersMustReferToRealEdges() {
        val bus = TimingSignal("q", values = listOf("X", "0xA", "0xA", "Z"))
        assertEquals(listOf(TimingRun(0, 1, "X"), TimingRun(1, 3, "0xA"), TimingRun(3, 4, "Z")), bus.runs())
        val time = TimingSpec(signals = listOf(TimingSignal("clk", "0101"), bus),
            markers = listOf(TimingMarker(1, "rise", "clk"), TimingMarker(2, "fall", "clk")))
        time.validate()
        for (bad in listOf(time.copy(step = 0.0), time.copy(signals = listOf(bus, bus)),
            time.copy(signals = time.signals + TimingSignal("en", "01")),
            time.copy(signals = time.signals + TimingSignal("d", "01_1")),
            time.copy(markers = listOf(TimingMarker(1, "edge", "q"))),
            time.copy(markers = listOf(TimingMarker(5, "later"))),
            time.copy(markers = listOf(TimingMarker(0, "previous", "clk"))))) {
            assertTrue(runCatching { bad.validate() }.isFailure)
        }
    }

    @Test fun oldPlotsStillSerializeWithoutAnyNewKeys() {
        val raw = ledger.encodeToString(PlotSpec.serializer(), PlotSpec())
        // The p6 file key uses the entire serialized payload, including nulls, order and defaults.
        val previous = """{"title":"","x":{"label":"","unit":"","min":null,"max":null,"grid":true,"ticks":null,"tickLabels":{},"position":"auto"},"y":{"label":"","unit":"","min":null,"max":null,"grid":true,"ticks":null,"tickLabels":{},"position":"auto"},"series":[],"legend":false,"markLines":[],"markAreas":[],"widthPx":960,"heightPx":560,"shades":[],"equalAspect":false,"voronoi":null,"polar":null}"""
        assertEquals(previous, raw)
        assertEquals(PlotSpec(), Json.decodeFromString(PlotSpec.serializer(), previous))
        assertEquals(660, PlotSpec().plotHeight(1000))
        assertEquals(820, PlotSpec(equalAspect = true).plotHeight(1000))
    }
}

package com.moge.app.data.parse

import com.moge.app.domain.diagram.DiagramParser
import com.moge.app.domain.plot.Axis
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.Series
import com.moge.app.ui.figure.PlotCoordinateProjector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class FigureSpecEditorTest {
    private val ledger = Json { encodeDefaults = true }
    private fun plot(json: String) =
        ReplyFigure.Plot(ReplyParser.parsePlot(Json.parseToJsonElement(json).jsonObject, mutableListOf()))
    private val simple = plot("""{"title":"f","series":[{"expr":"sin(x)"}]}""")

    private fun roundTrip(model: ReplyFigure) {
        val json = FigureSpecEditor.source(model)
        assertEquals(json, model, FigureSpecEditor.parse(model, json))
        assertEquals(model, FigureSpecEditor.quick(model, FigureFields.from(model)))
    }

    @Test fun expressionAndPointSeriesRetainDecorationsAndLegendDefaults() {
        roundTrip(simple)
        val model = plot("""{
            "x":{"min":-2,"max":3,"ticks":[0,1],"tickLabels":{"0":"零点","1":"a"}},
            "legend":false,"series":[{"expr":"x^2","fill":true},{"points":[[0,1],[1,2]],"colorIndex":0,"style":"marker"}],
            "markLines":[{"x":0}],"markAreas":[{"x0":1,"x1":3}],
            "shades":[{"points":[[0,1],[1,2],[2,0]]},{"x0":0,"x1":1,"upper":"x"}]
        }""")
        roundTrip(model)
        assertFalse(FigureSpecEditor.source(model).contains("\"first\""))
        roundTrip(plot("""{"polar":{"radiusMax":4,"angleStepDegrees":45},"series":[{"expr":"2+sin(theta)"}]}"""))
        roundTrip(plot("""{"voronoi":{"sites":[{"x":1,"y":0},{"x":-1,"y":0}],"highlight":[1]}}"""))
    }

    @Test fun diagramPortsAndSpecializedProfilesKeepTheirTopology() {
        val path = "/diagrams/communication/shared-carrier-qam-receiver.json"
        for (raw in listOf(
            requireNotNull(javaClass.getResource(path)).readText(),
            """{"nodes":[{"id":"in","label":"Input"}],"edges":[]}""",
            """{"profile":"convolutional_encoder","coding":{"generators":[[0,1,2],[0,2]],"memory":2}}""",
            """{"profile":"lfsr","lfsr":{"stages":3,"taps":[1,3]}}""",
        )) {
            val figure = ReplyFigure.Diagram(DiagramParser.parseOne(Json.parseToJsonElement(raw).jsonObject))
            assertFalse(FigureSpecEditor.supportsRanges(figure))
            roundTrip(figure)
            val edited = FigureSpecEditor.quick(figure, FigureFields("微调"))
            assertEquals(ReplyFigure.Diagram(figure.spec.copy(title = "微调")), edited)
        }
    }

    @Test fun communicationDiagramsSurviveSwitchingToJsonAndBack() {
        fun resource(file: String) = requireNotNull(javaClass.getResource("/diagrams/communication/$file")).readText()
        for (entry in Json.parseToJsonElement(resource("manifest.json")).jsonArray) {
            val slug = entry.jsonObject.getValue("slug").jsonPrimitive.content
            val spec = DiagramParser.parseOne(Json.parseToJsonElement(resource("$slug.json")).jsonObject)
            roundTrip(ReplyFigure.Diagram(spec))
        }
    }

    @Test fun narrowedViewportReallyClipsOutliersAndCanReturnToAutoRange() {
        val original = ReplyFigure.Plot(PlotSpec(series = listOf(
            Series(points = listOf(-5.0 to -100.0, 0.0 to 0.0, 5.0 to 100.0)))))
        val edited = FigureSpecEditor.quick(original, FigureFields("近看", "-1", "1", "-2", "2")) as ReplyFigure.Plot
        val p = PlotCoordinateProjector(edited.spec, 900f, 600f) { _, _ -> 10f }
        assertEquals(-1.0, p.xLo, 0.0)
        assertEquals(1.0, p.xHi, 0.0)
        assertEquals(-2.0, p.yLo, 0.0)
        assertEquals(2.0, p.yHi, 0.0)
        roundTrip(edited)
        val auto = FigureSpecEditor.quick(edited, FigureFields("还原")) as ReplyFigure.Plot
        assertEquals(Axis(), auto.spec.x)
        assertEquals(Axis(), auto.spec.y)
        assertEquals(original.spec.series, auto.spec.series)
        assertFalse(ledger.encodeToString(PlotSpec.serializer(), original.spec).contains("\"fixed\""))
    }

    @Test fun invalidRangesAndUntrustedJsonCannotReplaceTheSource() {
        for ((a, b) in listOf("NaN" to "10", "" to "1", "3" to "3", "1" to "-1", "0" to "Infinity", "-1e300" to "1e300")) {
            assertThrows(IllegalArgumentException::class.java) {
                FigureSpecEditor.quick(simple, FigureFields("bad", a, b))
            }
        }
        for (raw in listOf(
            """{"series":[{"expr":"x+"}]}""",
            """{"series":[{"expr":"foo(x)"}]}""",
            """{"series":[{"expr":"x","style":"illegal"}]}""",
            """{"series":[{"points":[[1,2,3]]}]}""",
            """{"series":[{"expr":"x"}],"x":{"min":7,"max":5}}""",
            """{"series":[{"expr":"x"}],"other":1}""",
            """{"series":[{"expr":"x"}],"widthPx":999999}""",
            """{"series":[{"expr":"x"}],"title":"unfinished""",
            "[".repeat(10_000) + "]".repeat(10_000),
            "{}".repeat(130_000),
        )) {
            assertTrue(raw.take(80), runCatching { FigureSpecEditor.parse(simple, raw) }.isFailure)
        }
        assertEquals("sin(x)", simple.spec.series.single().expr)
    }
}

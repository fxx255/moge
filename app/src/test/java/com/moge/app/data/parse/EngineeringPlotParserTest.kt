package com.moge.app.data.parse

import com.moge.app.data.llm.LEGACY_SOLVE_SYSTEM_PROMPT
import com.moge.app.data.llm.SOLVE_SYSTEM_PROMPT
import com.moge.app.data.llm.tools.FigureToolCatalog
import com.moge.app.data.llm.tools.FigureTools
import com.moge.app.domain.plot.PlotSpec
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class EngineeringPlotParserTest {
    private val storage = Json { encodeDefaults = true }
    private val families = listOf("poleZero", "bode", "timing")

    private fun examples(family: String) = FigureToolCatalog.guide(family).lineSequence()
        .filter { it.startsWith("{") }.toList()

    private fun plot(source: String): ReplyFigure.Plot {
        val response = ReplyParser.parse("""{"reply":"[[FIGURE:1]]","plots":[$source]}""")
        assertEquals(emptyList<String>(), response.warnings)
        return response.orderedFigures().single() as ReplyFigure.Plot
    }

    private fun roundTrip(model: ReplyFigure.Plot) {
        val json = FigureSpecEditor.source(model)
        assertEquals(json, model, FigureSpecEditor.parse(model, json))
        assertEquals(model, FigureSpecEditor.quick(model, FigureFields.from(model)))
        val ledger = storage.encodeToString(PlotSpec.serializer(), model.spec)
        assertEquals(model.spec, Json.decodeFromString(PlotSpec.serializer(), ledger))
    }

    @Test fun guideExamplesWorkUnmodifiedThroughBothProtocolsAndTheEditor() = runBlocking {
        val kinds = FigureToolCatalog.definitions.first()["parameters"]!!.jsonObject["properties"]!!
            .jsonObject["kind"]!!.jsonObject["enum"]!!.jsonArray.map { it.jsonPrimitive.content }
        for (kind in families) {
            assertTrue(kind in kinds)
            assertTrue(kind in SOLVE_SYSTEM_PROMPT)
            assertEquals(if (kind == "bode") 2 else 1, examples(kind).size)
            for (source in examples(kind)) {
                assertTrue(LEGACY_SOLVE_SYSTEM_PROMPT.contains(source))
                assertFalse(SOLVE_SYSTEM_PROMPT.contains(source))
                assertFalse(FigureToolCatalog.guide("curve").contains(source))
                val model = plot(source)
                val args = Json.parseToJsonElement(source).jsonObject
                val submitted = mutableListOf<ReplyFigure>()
                val tools = FigureTools { submitted += it; true }
                val status = tools.execute("render_figure", buildJsonObject {
                    put("figure_id", 1); put("type", "plot"); put("spec", args)
                })
                assertEquals(status, "ok", Json.parseToJsonElement(status).jsonObject["status"]!!.jsonPrimitive.content)
                assertEquals(model, submitted.single())
                assertEquals(model, tools.figures.single())
                assertEquals(model, tools.acceptedDrafts.getValue(1).previewModel())
                assertEquals(model, ReplyParser.parse(source).orderedFigures().single())
                roundTrip(model)
            }
        }
    }

    @Test fun partialRowsOnlyReachThePreviewNotFinalValidation() {
        val prefixes = listOf(
            """{"poleZero":{"domain":"s","poles":[[-1,0],[-2""",
            """{"bode":{"samples":[[1,0,-5],[10,-3,-45],[100,-20""",
            """{"timing":{"signals":[{"name":"clk","levels":"0101"},{"name":"D","values":["A","B""",
        )
        for ((index, raw) in prefixes.withIndex()) {
            val spec = requireNotNull(StreamingPartialJson.objectOrNull(raw))
            val draft = LiveFigureDraft(1, "plot", spec)
            val model = (draft.previewModel() as ReplyFigure.Plot).spec
            when (index) {
                0 -> assertEquals(listOf(listOf(-1.0, 0.0)), model.poleZero?.poles)
                1 -> assertEquals(2, model.bode?.samples?.size)
                else -> assertEquals("0101", model.timing?.signals?.single()?.levels)
            }
            assertNull(draft.copy(completed = true).previewModel())
            assertTrue(ReplyParser.parse("""{"plots":[$spec]}""").warnings.isNotEmpty())
        }
    }

    @Test fun quickEditControlsValidateDomainSpecificLimitsAndRoundTrip() {
        val bode = plot(examples("bode").first())
        val fields = FigureFields("实测范围", "1", "100", "-36", "22")
        val cropped = FigureSpecEditor.quick(bode, fields) as ReplyFigure.Plot
        assertEquals(fields, FigureFields.from(cropped))
        assertTrue(cropped.spec.x.fixed)
        roundTrip(cropped)
        assertThrows(IllegalArgumentException::class.java) {
            FigureSpecEditor.quick(bode, fields.copy(xMin = "-1"))
        }
        val timing = plot(examples("timing").first())
        assertFalse(FigureSpecEditor.supportsRanges(timing))
        val edited = FigureSpecEditor.quick(timing, FigureFields("CLK", timeStep = "2.5")) as ReplyFigure.Plot
        assertEquals(2.5, edited.spec.timing!!.step, 0.0)
        roundTrip(edited)
        assertThrows(IllegalArgumentException::class.java) {
            FigureSpecEditor.quick(timing, FigureFields("CLK", timeStep = "0"))
        }
    }

    @Test fun invalidFigureKeepsItsSlotAndCannotOverwriteAValidOne() = runBlocking {
        val valid = examples("poleZero").first()
        val invalid = listOf(
            """{"poleZero":{"domain":"z","poles":[[0.4,0]],"roc":{"min":0.2,"max":0.8}}}""",
            """{"poleZero":{"domain":"s","zeros":[[0,0]]},"bode":{"poles":[1]}}""",
            """{"series":[{"expr":"x"}],"bode":{"poles":[10]}}""",
            """{"bode":{"gainDb":0,"bad":true}}""",
            """{"bode":"wrong","series":[{"expr":"x"}]}""",
            """{"bode":{"samples":[[1,9,10],[0,8,20]]}}""",
            """{"timing":{"signals":[{"name":"CLK","levels":"000"}],"markers":[{"index":1,"label":"bad","signal":"CLK"}]}}""",
        )
        for (source in invalid) {
            val result = ReplyParser.parse("""{"reply":"[[FIGURE:1]] [[FIGURE:2]]","plots":[$source,$valid]}""")
            assertTrue(source, result.warnings.isNotEmpty())
            assertEquals(listOf(ReplyFigure.Missing, plot(valid)), result.orderedFigures())
            val tools = FigureTools { true }
            suspend fun publish(raw: String) = tools.execute("render_figure", buildJsonObject {
                put("figure_id", 1); put("type", "plot"); put("spec", Json.parseToJsonElement(raw))
            })
            publish(valid)
            assertTrue(source, publish(source).contains("error"))
            assertEquals(plot(valid), tools.figures.single())
        }
    }
}

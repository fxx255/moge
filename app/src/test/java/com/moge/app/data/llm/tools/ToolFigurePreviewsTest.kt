package com.moge.app.data.llm.tools

import com.moge.app.data.credential.AiApiProtocol
import com.moge.app.data.llm.StreamEvent
import com.moge.app.data.parse.LiveFigureDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ToolFigurePreviewsTest {
    private var nanos = 0L
    private val frames = mutableListOf<Map<Int, LiveFigureDraft>>()
    private val channel = ToolFigurePreviews({ frames += (it as StreamEvent.Figures).drafts }) { nanos }
    private fun call(raw: String, name: String = "render_figure") = buildJsonObject {
        put("name", name)
        put("arguments", raw)
    }
    private val axes = """{"figure_id":1,"type":"plot","spec":{"x":{"min":-4,"max":4}"""
    private val first = ""","series":[{"expr":"sin(x)"}"""
    private val last = """,{"expr":"cos(x)"}]}}"""

    @Test fun throttlesPerCallAndReconcilesValidatedFinalAndRejectedCorrection() = runBlocking {
        channel.fragment(2, call(axes))
        channel.fragment(4, call(axes.replace("id\":1", "id\":3")))
        assertEquals(setOf(1, 3), frames.last().keys)
        nanos = 99_999_999
        channel.fragment(2, call(axes + first))
        assertEquals(2, frames.size)
        nanos++
        channel.fragment(2, call(axes + first))
        assertEquals(1, frames.last().getValue(1).partialSpec["series"]!!.jsonArray.size)
        val good = LiveFigureDraft(1, "plot", Json.parseToJsonElement(axes + first + last).jsonObject["spec"]!!.jsonObject, true)
        val accepted = mapOf(1 to good)
        channel.finishRound(accepted)
        assertEquals(accepted, frames.last())
        assertEquals(4, frames.size)
        channel.fragment(2, call(axes))
        assertFalse(frames.last().getValue(1).completed)
        channel.finishRound(accepted)
        assertEquals(accepted, frames.last())
        assertEquals(6, frames.size)
    }

    @Test fun guideDocumentAndInvalidParametersAreNeverExposed() = runBlocking {
        channel.fragment(0, call(axes, "read_document"))
        channel.fragment(1, call(axes, "get_figure_guide"))
        channel.fragment(2, call(axes.replace("plot", "unknown")))
        channel.fragment(3, call(axes.replace("id\":1", "id\":5")))
        channel.fragment(4, call(axes.replace("id\":1", "id\":0")))
        channel.fragment(5, call(axes.replace("id\":1", "id\":[]")))
        channel.fragment(6, call(axes + " ".repeat(82_000)))
        assertTrue(frames.isEmpty())
    }

    @Test fun fragmentedChatNamesAndArgumentsStayByteExactAndDoNotTouchBody() = runBlocking {
        val decoder = ToolRoundDecoder(AiApiProtocol.CHAT_COMPLETIONS, { fail("not text") }, {}, channel)
        suspend fun delta(name: String, fragment: String) {
            val tool = buildJsonObject {
                put("id", "chat-1"); put("index", 0)
                put("function", call(fragment, name))
            }
            decoder.accept(buildJsonObject { put("choices", buildJsonArray { add(buildJsonObject {
                put("delta", buildJsonObject { put("tool_calls", JsonArray(listOf(tool))) })
            }) }) })
            nanos += 100_000_000
        }
        delta("render_", axes.take(5))
        delta("figure", axes.drop(5))
        assertTrue(frames.single().getValue(1).partialSpec.containsKey("x"))
        delta("", first)
        assertEquals(1, frames.last().getValue(1).partialSpec["series"]!!.jsonArray.size)
        delta("", last)
        val result = decoder.result()
        assertEquals("", result.text)
        assertEquals(ModelToolCall("chat-1", "render_figure", axes + first + last), result.calls.single())
        assertEquals(2, frames.last().getValue(1).partialSpec["series"]!!.jsonArray.size)
    }

    @Test fun responsesArgumentsPreviewIsNotReplayedOrUsedInsteadOfAuthoritativeDone() = runBlocking {
        val decoder = ToolRoundDecoder(AiApiProtocol.RESPONSES, { fail("not text") }, {}, channel)
        decoder.accept(buildJsonObject {
            put("output_index", 2)
            put("item", buildJsonObject {
                put("type", "function_call"); put("name", "render_figure")
                put("call_id", "responses-1"); put("arguments", "")
            })
        }, "response.output_item.added")
        decoder.accept(buildJsonObject {
            put("output_index", 2); put("delta", axes + first)
        }, "response.function_call_arguments.delta")
        assertTrue(frames.single().getValue(1).partialSpec.containsKey("series"))
        assertEquals(axes + first, decoder.result().calls.single().arguments)
        val corrected = (axes + first + last).replace("sin(x)", "x^2")
        decoder.accept(buildJsonObject {
            put("output_index", 2); put("arguments", corrected)
        }, "response.function_call_arguments.done")
        assertEquals(corrected, decoder.result().calls.single().arguments)
        assertEquals(corrected, decoder.result().replay.single()["arguments"]!!.jsonPrimitive.content)
    }

    @Test fun rendererFailureRestoresOnlyTheAlreadyRenderedVersion() = runBlocking {
        val tools = FigureTools(this) { (it as com.moge.app.data.parse.ReplyFigure.Plot).spec.title == "original" }
        suspend fun submit(id: Int, title: String) {
            val args = """{"figure_id":$id,"type":"plot","spec":{"title":"$title","series":[{"expr":"x"}]}}"""
            val result = tools.execute("render_figure", Json.parseToJsonElement(args).jsonObject)
            assertTrue(result, result.contains("accepted"))
        }
        submit(1, "original")
        submit(1, "bad replacement")
        submit(2, "unrenderable")
        channel.finishRound(tools.acceptedDrafts)
        assertEquals(setOf(1, 2), frames.last().keys)
        tools.awaitRenders()
        channel.finishRound(tools.acceptedDrafts)
        assertEquals(setOf(1), frames.last().keys)
        assertEquals("original", frames.last().getValue(1).partialSpec["title"]!!.jsonPrimitive.content)
    }

    @Test fun collectorCancellationIsNotAValidationFailure() = runBlocking {
        val cancelled = CancellationException("leave")
        val previews = ToolFigurePreviews({ throw cancelled })
        try {
            previews.fragment(1, call(axes))
            fail("must propagate cancellation")
        } catch (failure: CancellationException) { assertSame(cancelled, failure) }
    }
}

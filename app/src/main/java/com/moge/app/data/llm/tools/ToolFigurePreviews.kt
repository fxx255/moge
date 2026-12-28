package com.moge.app.data.llm.tools

import com.moge.app.data.llm.StreamEvent
import com.moge.app.data.parse.LiveFigureDraft
import com.moge.app.data.parse.StreamingPartialJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Scoped to one solve, called serially by the SSE reader and the tool loop. */
internal class ToolFigurePreviews(
    private val emit: suspend (StreamEvent) -> Unit,
    private val clock: () -> Long = System::nanoTime,
) {
    private val last = mutableMapOf<Int, Long>()
    private var shown = emptyMap<Int, LiveFigureDraft>()

    suspend fun fragment(index: Int, function: JsonObject) {
        if ((function["name"] as? JsonPrimitive)?.contentOrNull != "render_figure") return
        val raw = (function["arguments"] as? JsonPrimitive)?.contentOrNull ?: return
        if (raw.isBlank() || (index !in last && last.size >= 8)) return
        val now = clock()
        if (last[index]?.let { now - it < 100_000_000L } == true) return
        last[index] = now
        val args = StreamingPartialJson.objectOrNull(raw) ?: return
        val id = (args["figure_id"] as? JsonPrimitive)?.intOrNull ?: return
        if (id !in 1..FigureTools.MAX_FIGURES) return
        val type = (args["type"] as? JsonPrimitive)?.contentOrNull ?: return
        if (type != "plot" && type != "diagram") return
        val spec = args["spec"] as? JsonObject ?: return
        if (spec.isEmpty()) return
        val draft = LiveFigureDraft(id, type, spec)
        if (shown[id] != draft) publish(shown + (id to draft))
    }

    // Always flush the final validated snapshot, even within the throttle interval.
    // A rejected correction restores the previous accepted version of that slot.
    suspend fun finishRound(accepted: Map<Int, LiveFigureDraft>) {
        last.clear()
        if (accepted != shown) publish(accepted.toMap())
    }

    private suspend fun publish(value: Map<Int, LiveFigureDraft>) {
        shown = value
        emit(StreamEvent.Figures(value))
    }
}

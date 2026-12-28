package com.moge.app.data.parse

import com.moge.app.domain.diagram.DiagramParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** An invalid suffix must neither erase the previous frame nor relax final validation. */
internal fun LiveFigureDraft.previewModel(): ReplyFigure? = try {
    when (type) {
        "plot" -> ReplyFigure.Plot(ReplyParser.parsePlot(partialSpec, mutableListOf(), preview = !completed))
        "diagram" -> ReplyFigure.Diagram(DiagramParser.parseOne(if (completed) partialSpec else readyNodes()))
        else -> null
    }
} catch (_: IllegalArgumentException) { null }
catch (_: IllegalStateException) { null }

private fun LiveFigureDraft.readyNodes(): JsonObject {
    fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
    val nodes = (partialSpec["nodes"] as? JsonArray)?.filterIsInstance<JsonObject>()
        ?.filter { it.string("id").isNotBlank() && it.string("label").isNotBlank() } ?: return partialSpec
    val ids = nodes.map { it.string("id") }.toSet()
    val edges = (partialSpec["edges"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        .filter { it.string("from") in ids && it.string("to") in ids }
    return JsonObject(partialSpec + ("nodes" to JsonArray(nodes)) + ("edges" to JsonArray(edges)))
}

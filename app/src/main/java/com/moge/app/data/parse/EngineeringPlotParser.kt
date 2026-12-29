package com.moge.app.data.parse

import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.validateEngineering
import kotlinx.serialization.json.*

private val families = listOf("poleZero", "bode", "timing")

internal fun JsonObject.hasEngineeringPlot() = families.any { it in this && this[it] !is JsonNull }

internal fun parseEngineeringPlot(obj: JsonObject, preview: Boolean): PlotSpec {
    require(families.count { obj[it] is JsonObject } == 1) { "请提供一种完整工科图规格" }
    val source = if (preview) obj.readyRows() else obj
    return Json.decodeFromJsonElement(PlotSpec.serializer(), source).validateEngineering()
}

/** Streaming only: preserve filled rows while the next pair, sample, bus or label arrives. */
private fun JsonObject.readyRows(): JsonObject {
    val key = families.first { this[it] is JsonObject }
    val fields = getValue(key).jsonObject.toMutableMap()
    fun completeRows(name: String, columns: Int) {
        val rows = fields[name] as? JsonArray ?: return
        fields[name] = JsonArray(rows.takeWhile { it is JsonArray && it.size == columns })
    }
    when (key) {
        "poleZero" -> {
            completeRows("zeros", 2)
            completeRows("poles", 2)
        }
        "bode" -> completeRows("samples", 3)
        "timing" -> {
            val lanes = fields["signals"] as? JsonArray ?: return this
            fun JsonElement.length(): Int {
                val row = this as? JsonObject ?: return 0
                return (row["levels"] as? JsonPrimitive)?.contentOrNull?.length
                    ?: (row["values"] as? JsonArray)?.size ?: 0
            }
            val size = lanes.firstOrNull()?.length() ?: return this
            fields["signals"] = JsonArray(lanes.takeWhile { it.length() == size })
        }
    }
    return JsonObject(this + (key to JsonObject(fields)))
}

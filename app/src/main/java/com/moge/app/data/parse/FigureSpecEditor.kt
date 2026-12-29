package com.moge.app.data.parse

import com.moge.app.domain.diagram.DiagramLimits
import com.moge.app.domain.diagram.DiagramParser
import com.moge.app.domain.diagram.DiagramSpec
import com.moge.app.domain.plot.Axis
import com.moge.app.domain.plot.ExprEval
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.compilePolarExpression
import com.moge.app.domain.plot.isEngineering
import com.moge.app.domain.plot.validateEngineering
import kotlinx.serialization.json.*

internal data class FigureFields(
    val title: String,
    val xMin: String = "",
    val xMax: String = "",
    val yMin: String = "",
    val yMax: String = "",
    val timeStep: String = "",
) {
    companion object {
        fun from(figure: ReplyFigure) = when (figure) {
            is ReplyFigure.Plot -> with(figure.spec) {
                FigureFields(title, x.min.display(), x.max.display(), y.min.display(), y.max.display(),
                    timing?.step.display())
            }
            is ReplyFigure.Diagram -> FigureFields(figure.spec.title)
            ReplyFigure.Missing -> error("No figure")
        }

        private fun Double?.display() = this?.toString()?.removeSuffix(".0").orEmpty()
    }
}

internal object FigureSpecEditor {
    private val pretty = Json { prettyPrint = true }
    private const val MAX_CHARS = 256_000

    fun supportsRanges(figure: ReplyFigure) = figure is ReplyFigure.Plot && figure.spec.polar == null && figure.spec.timing == null

    /** Keep styles, manual ticks, layout profiles and annotations byte-for-byte in quick mode. */
    fun quick(figure: ReplyFigure, fields: FigureFields): ReplyFigure {
        val title = fields.title.trim()
        require(title.none { it.isISOControl() })
        return when (figure) {
            is ReplyFigure.Plot -> {
                require(title.length <= 80)
                val spec = figure.spec
                val updated = when {
                    spec.timing != null -> spec.copy(title = title, timing = spec.timing.copy(step = fields.timeStep.trim().toDouble()))
                    !supportsRanges(figure) -> spec.copy(title = title)
                    else -> spec.copy(title = title,
                        x = spec.x.range(fields.xMin, fields.xMax), y = spec.y.range(fields.yMin, fields.yMax))
                }
                ReplyFigure.Plot(if (updated.isEngineering) updated.validateEngineering() else updated)
            }
            is ReplyFigure.Diagram -> {
                require(title.length <= DiagramLimits.MAX_TITLE_CHARS)
                ReplyFigure.Diagram(figure.spec.copy(title = title))
            }
            ReplyFigure.Missing -> error("No figure")
        }
    }

    private fun Axis.range(from: String, to: String): Axis {
        if (from.isBlank() && to.isBlank()) return copy(min = null, max = null, fixed = false)
        val a = from.trim().toDouble()
        val b = to.trim().toDouble()
        require(a.isFinite() && b.isFinite() && a < b && (b - a).isFinite())
        require(kotlin.math.abs(a) <= 1e18 && kotlin.math.abs(b) <= 1e18 && b - a >= 1e-18)
        return copy(min = a, max = b, fixed = fixed || a != min || b != max)
    }

    fun source(figure: ReplyFigure): String {
        val obj = when (figure) {
            is ReplyFigure.Plot -> coordinates(Json.encodeToJsonElement(PlotSpec.serializer(), figure.spec), toWire = true)
            is ReplyFigure.Diagram -> Json.encodeToJsonElement(DiagramSpec.serializer(), figure.spec)
            ReplyFigure.Missing -> error("No figure")
        }
        val readable = pretty.encodeToString(JsonElement.serializer(), obj)
        return if (readable.length < 32_000) readable else obj.toString()
    }

    /** Only complete JSON is accepted. Reuse the same point, expression, topology and
     * complexity limits as the tool; don't silently drop unknown keys or truncate input. */
    fun parse(original: ReplyFigure, raw: String): ReplyFigure {
        require(raw.length in 2..MAX_CHARS)
        checkDepth(raw)
        val obj = Json.parseToJsonElement(raw).jsonObject
        return when (original) {
            is ReplyFigure.Plot -> {
                val spec = Json.decodeFromJsonElement(PlotSpec.serializer(), coordinates(obj, toWire = false))
                require(spec.widthPx == original.spec.widthPx && spec.heightPx == original.spec.heightPx)
                val canonical = JsonObject(obj + mapOf(
                    "legend" to JsonPrimitive(spec.legend), "equalAspect" to JsonPrimitive(spec.equalAspect),
                    "series" to JsonArray(obj["series"]?.jsonArray.orEmpty().mapIndexed { i, value ->
                        JsonObject(value.jsonObject + ("colorIndex" to JsonPrimitive(spec.series[i].colorIndex)))
                    }),
                ))
                val warnings = mutableListOf<String>()
                val parsed = ReplyParser.parsePlot(canonical, warnings)
                require(warnings.isEmpty() && parsed == spec)
                // The expression compiler checks symbols; executing once also detects
                // incomplete operand stacks. A pole at 0 is legal and may yield infinity.
                spec.series.forEach { series ->
                    series.expr?.let { expr ->
                        require(series.points.isNullOrEmpty())
                        val evaluate = if (spec.polar != null) compilePolarExpression(expr) else ExprEval.compile(expr)
                        evaluate(0.0)
                    }
                }
                spec.shades.filter { it.points == null }.forEach {
                    ExprEval.compile(it.upper)(0.0)
                    ExprEval.compile(it.lower)(0.0)
                }
                fun Axis.edited(previous: Axis) = if (min != null && max != null &&
                    (min != previous.min || max != previous.max)) copy(fixed = true) else this
                val updated = ReplyFigure.Plot(spec.copy(
                    x = spec.x.edited(original.spec.x), y = spec.y.edited(original.spec.y),
                ))
                quick(updated, FigureFields.from(updated))
            }
            is ReplyFigure.Diagram -> {
                val spec = Json.decodeFromJsonElement(DiagramSpec.serializer(), obj)
                val wire = if ("edges" in obj) obj else JsonObject(obj + ("edges" to JsonArray(emptyList())))
                val parsed = DiagramParser.parseOne(wire)
                require(parsed == spec)
                ReplyFigure.Diagram(parsed)
            }
            ReplyFigure.Missing -> error("No figure")
        }
    }

    // Reject pathological nesting before allocating a tree or walking generated serializers.
    private fun checkDepth(raw: String) {
        var depth = 0
        var quoted = false
        var escaped = false
        for (c in raw) {
            if (escaped) escaped = false
            else if (quoted && c == '\\') escaped = true
            else if (c == '"') quoted = !quoted
            else if (!quoted && (c == '{' || c == '[')) require(++depth <= 32)
            else if (!quoted && (c == '}' || c == ']')) require(--depth >= 0)
        }
        require(depth == 0 && !quoted)
    }

    // Stored Kotlin Pair uses {first,second}; the model and the editor use [x,y].
    private fun coordinates(value: JsonElement, toWire: Boolean, depth: Int = 0): JsonElement {
        require(depth <= 32)
        return when (value) {
            is JsonArray -> JsonArray(value.map { coordinates(it, toWire, depth + 1) })
            is JsonObject -> JsonObject(value.mapValues { (key, child) ->
                if (key != "points") coordinates(child, toWire, depth + 1)
                else JsonArray(child.jsonArray.map { pair ->
                    if (toWire) JsonArray(listOf(pair.jsonObject.getValue("first"), pair.jsonObject.getValue("second")))
                    else {
                        require(pair.jsonArray.size == 2)
                        JsonObject(mapOf("first" to pair.jsonArray[0], "second" to pair.jsonArray[1]))
                    }
                })
            })
            else -> value
        }
    }
}

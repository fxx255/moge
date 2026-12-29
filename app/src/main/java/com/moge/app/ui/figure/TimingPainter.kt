package com.moge.app.ui.figure

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.moge.app.domain.plot.MARKER_ROW_HEIGHT
import com.moge.app.domain.plot.TimingSignal
import com.moge.app.domain.plot.TimingSpec
import com.moge.app.domain.plot.markerKeyHeight
import com.moge.app.ui.figure.FigureScene.Phase
import kotlin.math.min

/** Equal-width sample cells; a marker at k belongs to the boundary before cell k. */
internal fun EngineeringInk.timing(model: TimingSpec) {
    header("t", "Δt = " + axisNumber(model.step) + " " + model.unit)
    val keyHeight = model.markerKeyHeight
    val b = RectF(184f, 188f, 951f, height - keyHeight - 102f)
    val pitch = b.height() / model.signals.size
    val cell = b.width() / model.steps
    val half = pitch * .255f
    fun x(index: Int) = b.left + index * cell
    fun center(index: Int) = b.top + pitch * (index + .5f)
    val colors = listOf(blue, green, theme.seriesColors[4], red)
    fun ink(i: Int) = colors[i % colors.size]
    val guideColor = theme.seriesColors[3]
    val markers = model.markers.sortedBy { it.index }

    scene.layer("ticks", Phase.FRAME) { c ->
        val grid = pen(theme.grid, 1.6f)
        val divider = pen(theme.grid, 2.2f)
        for (i in 0..model.signals.size) {
            val y = b.top + pitch * i
            if (i != model.signals.size && i % 2 == 0) {
                c.drawRoundRect(32f, y, b.right, y + pitch, 9f, 9f, tint(theme.axis, 9))
            }
            c.drawLine(34f, y, b.right, y, divider)
        }
        val stride = when {
            model.steps <= 8 -> 1
            model.steps <= 16 -> 2
            else -> 4
        }
        for (i in 0..model.steps) {
            val major = i == model.steps || i % stride == 0
            c.drawLine(x(i), b.top, x(i), b.bottom, if (major) divider else grid)
            if (major) {
                c.drawLine(x(i), b.bottom, x(i), b.bottom + 10f, pen(theme.axis))
                if (i == model.steps || (model.steps - i) * cell > 72f) {
                    text(c, axisNumber(i * model.step), x(i), b.bottom + 42f, 24f,
                        theme.subText, maxWidth = min(78f, cell * stride - 6f))
                }
            }
        }
        c.drawLine(b.left, b.bottom, b.right + 16f, b.bottom, pen(theme.axis, 2.5f))
        arrow(c, b.right + 25f, b.bottom, 1f, 0f, theme.axis)
        text(c, "t / " + model.unit, b.left - 24f, b.bottom + 42f, 25f, theme.text, Paint.Align.RIGHT, 129f)
        model.signals.forEachIndexed { index, signal ->
            val y = center(index)
            c.drawRoundRect(36f, y - 21, 43f, y + 21, 3.5f, 3.5f, tint(ink(index), 255))
            text(c, signal.name, 56f, y, 26f, ink(index), Paint.Align.LEFT, b.left - 72f, true)
        }
        for (marker in markers) {
            val x = x(marker.index)
            c.drawLine(x, 165f, x, b.bottom, pen(guideColor, 2.6f, dashed = true))
        }
    }
    model.signals.forEachIndexed { index, signal ->
        val y = center(index)
        val area = RectF(b.left - 4, y - half - 6, b.right + 4, y + half + 6)
        if (signal.values.isNotEmpty()) bus(signal, index, ink(index), area, cell, y, half, ::x)
        else levels(signal, index, ink(index), area, cell, y, half, ::x)
    }
    scene.layer("edge-labels", Phase.LABEL) { c ->
        markers.forEachIndexed { i, marker ->
            val px = x(marker.index)
            val gap = min(markers.getOrNull(i - 1)?.let { px - x(it.index) } ?: 180f,
                markers.getOrNull(i + 1)?.let { x(it.index) - px } ?: 180f)
            val w = (gap - 5f).coerceIn(18f, if (keyHeight > 0) 46f else 150f)
            val middle = px.coerceIn(w / 2 + 16f, width - w / 2 - 16f)
            c.drawRoundRect(middle - w / 2, 118f, middle + w / 2, 164f, 12f, 12f, tint(guideColor, 23))
            val label = if (keyHeight > 0f) (i + 1).toString() else marker.label
            text(c, label, middle, 141f, 24f, guideColor, maxWidth = w - 6f, bold = true)
            if (keyHeight > 0f) {
                val left = 42f + (i % 2) * 460f
                val y = b.bottom + 100f + (i / 2) * MARKER_ROW_HEIGHT
                c.drawRoundRect(left, y - 19f, left + 38f, y + 19f, 10f, 10f, tint(guideColor, 23))
                text(c, label, left + 19f, y, 23f, guideColor, bold = true)
                text(c, marker.label, left + 52f, y, 24f, theme.text, Paint.Align.LEFT, 380f)
            }
            if (marker.signal != null) {
                val lane = model.signals.indexOfFirst { it.name == marker.signal }
                val direction = if (model.signals[lane].levels[marker.index] == '1') -1f else 1f
                val y = center(lane)
                c.drawLine(px, y - direction * half, px, y + direction * half, pen(guideColor, 5f))
                arrow(c, px, y + direction * (half - 2f), 0f, direction, guideColor, 19f)
            }
        }
    }
}

private fun EngineeringInk.bus(
    signal: TimingSignal, index: Int, color: Int, area: RectF,
    cell: Float, y: Float, half: Float, x: (Int) -> Float,
) {
    val runs = signal.runs()
    val outline = Path()
    val notch = min(cell * .17f, 12f)
    for (run in runs) {
        val a = x(run.start)
        val b = x(run.end)
        val left = if (run.start == 0) 0f else notch
        val right = if (run.end == signal.size) 0f else notch
        outline.moveTo(a, y)
        outline.lineTo(a + left, y - half)
        outline.lineTo(b - right, y - half)
        outline.lineTo(b, y)
        outline.lineTo(b - right, y + half)
        outline.lineTo(a + left, y + half)
        outline.close()
    }
    scene.layer("bus-fill:$index", Phase.FILL, bounds = area) { it.drawPath(outline, tint(color, 19)) }
    scene.stroke("bus:$index", index, outline, pen(color, 4f), samples = signal.size)
    scene.layer("bus-words:$index", Phase.LABEL, bounds = area) { c ->
        for (run in runs) {
            val a = x(run.start)
            val b = x(run.end)
            val room = b - a - 2 * notch - 3f
            val middle = (a + b) * .5f
            // Don't squash a changing hex word down to a few pixels per glyph.
            if (room < min(half * 1.7f, run.value.length * 8f)) c.withSave {
                rotate(-90f, middle, y)
                text(c, run.value, middle, y, min(22f, room), color, maxWidth = 2 * half - 8f, bold = true)
            } else text(c, run.value, middle, y, 26f, color, maxWidth = room, bold = true)
        }
    }
}

private fun EngineeringInk.levels(
    signal: TimingSignal, index: Int, color: Int, area: RectF,
    cell: Float, y: Float, half: Float, x: (Int) -> Float,
) {
    val path = Path()
    val unknown = Path()
    val highZ = Path()
    val states = signal.levels.uppercase()
    var connected = false
    for ((i, level) in states.withIndex()) {
        val a = x(i)
        val b = x(i + 1)
        when (level) {
            'X' -> {
                unknown.moveTo(a, y - half); unknown.lineTo(b, y + half)
                unknown.moveTo(a, y + half); unknown.lineTo(b, y - half)
                connected = false
            }
            'Z' -> {
                highZ.moveTo(a, y); highZ.lineTo(b, y)
                connected = false
            }
            else -> {
                val v = y + if (level == '1') -half else half
                if (connected) path.lineTo(a, v) else path.moveTo(a, v)
                path.lineTo(b, v)
                connected = true
            }
        }
    }
    val prefix = "signal:$index"
    scene.stroke(prefix, index, path, pen(color, 5.2f), samples = states.length)
    if ('X' in states) scene.stroke("$prefix:X", index, unknown, pen(theme.subText, 3f))
    if ('Z' in states) {
        scene.stroke("$prefix:Z", index, highZ, pen(color, 3f, dashed = true))
        scene.layer("$prefix:Z-label", Phase.LABEL, bounds = area) { c ->
            states.forEachIndexed { i, value ->
                if (value == 'Z' && states.getOrNull(i - 1) != 'Z') {
                    text(c, "Z", x(i) + cell / 2, y - 17f, 21f, color, maxWidth = cell)
                }
            }
        }
    }
}

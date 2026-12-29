package com.moge.app.ui.figure

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.moge.app.domain.plot.BodeSpec
import com.moge.app.domain.plot.niceTicks
import com.moge.app.ui.figure.FigureScene.Phase
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** One shared log axis. The two vertical scales are independent; no phase wrapping. */
internal fun EngineeringInk.bode(model: BodeSpec) {
    val (lo, hi) = model.range(spec.x)
    val start = log10(lo)
    val end = log10(hi)
    val samples = model.points(spec.x)
    val frequency = if (model.unit == "Hz") "f" else "ω"
    header("H(jω)", "$frequency  /  " + model.unit)

    val db = samples.map { it.gainDb }
    val span = (db.max() - db.min()).coerceAtLeast(12.0)
    val dbMin = spec.y.min ?: (db.min() - span * .12)
    val dbMax = spec.y.max ?: (db.max() + span * .12)
    val angles = samples.map { it.degrees }
    val phaseMin = floor((angles.min() - 1e-8) / 45.0) * 45.0
    val phaseMax = ceil((angles.max() + 1e-8) / 45.0) * 45.0
    val magnitude = PlotPanel(RectF(122f, 162f, 955f, 414f), start, end, dbMin, dbMax)
    val phase = PlotPanel(RectF(122f, 556f, 955f, 815f), start, end, phaseMin, phaseMax)
    val corners = model.corners.filter { it > lo && it < hi }
    val powers = (ceil(start).toInt()..floor(end).toInt()).map { it.toDouble() }
    val stride = ceil(powers.size / 7.0).toInt().coerceAtLeast(1)
    val ticks = if (powers.size >= 2) powers.filterIndexed { index, _ -> index % stride == 0 }
        else (0..4).map { start + (end - start) * it / 4 }

    val frequencyLabels = tickLabels(ticks.map { 10.0.pow(it) })
    fun panel(c: Canvas, plot: PlotPanel, yTicks: List<Double>, title: String, color: Int) {
        val b = plot.bounds
        val grid = pen(theme.grid, 1.8f)
        val faint = pen(theme.grid, 1.15f)
        text(c, title, b.left, b.top - 33f, 28f, color, Paint.Align.LEFT, bold = true)
        if (end - start <= 6) {
            for (decade in floor(start).toInt()..floor(end).toInt()) for (minor in 2..9) {
                val log = decade + log10(minor.toDouble())
                if (log in start..end) c.drawLine(plot.x(log), b.top, plot.x(log), b.bottom, faint)
            }
        }
        for ((index, log) in ticks.withIndex()) {
            val x = plot.x(log)
            c.drawLine(x, b.top, x, b.bottom, grid)
            if (plot === phase) text(c, frequencyLabels[index], x, b.bottom + 34f,
                25f, theme.subText, maxWidth = 94f)
        }
        for ((y, label) in yTicks.zip(tickLabels(yTicks))) {
            val py = plot.y(y)
            c.drawLine(b.left, py, b.right, py, if (y == 0.0) pen(theme.markLine, 1.9f) else grid)
            text(c, label, b.left - 16f, py, 25f, theme.subText, Paint.Align.RIGHT, 90f)
        }
        c.drawRect(b, pen(theme.grid, 2f))
        c.drawLine(b.left, b.top, b.left, b.bottom, pen(theme.axis))
        c.drawLine(b.left, b.bottom, b.right, b.bottom, pen(theme.axis))
    }
    scene.layer("axes", Phase.FRAME) { c ->
        panel(c, magnitude, niceTicks(dbMin, dbMax, 4), "|H|  /  dB", blue)
        val step = if (phaseMax - phaseMin <= 180.0) 45.0 else 90.0
        val phaseTicks = if (phaseMax - phaseMin > 450) niceTicks(phaseMin, phaseMax, 5)
            else (ceil(phaseMin / step).toInt()..floor(phaseMax / step).toInt()).map { step * it }
        panel(c, phase, phaseTicks, "∠H  /  °", red)
        text(c, "$frequency  /  " + model.unit, phase.bounds.centerX(), 902f, 28f)
        val guides = pen(green, 2.6f, dashed = true)
        var lastNote = Float.NEGATIVE_INFINITY
        for (fc in corners) {
            val x = magnitude.x(log10(fc))
            for (panel in listOf(magnitude, phase)) {
                c.drawLine(x, panel.bounds.top, x, panel.bounds.bottom, guides)
            }
            val noteX = x.coerceIn(350f, 902f)
            if (noteX - lastNote >= 128f) {
                text(c, "$frequency = " + axisNumber(fc), noteX, 129f, 24f, green, maxWidth = 115f)
                lastNote = noteX
            }
        }
    }

    // A zoom may include empty margins: don't extend the measured slopes beyond the data.
    val edges = listOf(samples.first().frequency) + corners + samples.last().frequency
    if (model.samples.isEmpty()) {
        val straight = magnitude.trace(edges.map(::log10), edges.map(model::asymptote))
        scene.stroke("asymptote", 0, straight, pen(theme.markLine, 2.5f, dashed = true), magnitude.bounds)
    }
    val frequencies = samples.map { log10(it.frequency) }
    fun trace(plot: PlotPanel, values: List<Double>, ink: Int, key: String) {
        val count = if (model.samples.isEmpty()) 0 else samples.size
        val lengths = if (count == 0) null else SampleLengths(count)
        val path = plot.trace(frequencies, values, lengths)
        scene.stroke(key, if (plot === phase) 3 else 1, path, pen(ink, 5f), plot.bounds,
            samples = count, lengths = lengths)
    }
    trace(magnitude, db, blue, "gain")
    trace(phase, angles, red, "phase")

    scene.layer("slopes", Phase.LABEL) { c ->
        if (model.slopeAt(lo) != null) {
            text(c, "dB/dec", 106f, 465f, 22f, theme.subText, Paint.Align.RIGHT, 96f)
            edges.zipWithNext().forEachIndexed { index, (from, to) ->
                val a = magnitude.x(log10(from))
                val b = magnitude.x(log10(to))
                val slope = model.slopeAt(sqrt(from * to)) ?: return@forEachIndexed
                val ink = if (index % 2 == 0) blue else green
                if (b - a >= 14f) c.drawRoundRect(a + 3f, 443f, b - 3f, 487f, 10f, 10f, tint(ink, 24))
                if (b - a >= 46f) text(c, axisNumber(slope), (a + b) / 2, 465f, 25f, ink,
                    maxWidth = b - a - 12f, bold = true)
            }
        }
        for (point in samples) {
            if (point.frequency !in corners && (model.samples.size !in 1..18 ||
                    model.samples.none { it.first() == point.frequency })) continue
            fun dot(plot: PlotPanel, value: Double, color: Int) {
                val x = plot.x(log10(point.frequency))
                val y = plot.y(value)
                if (x !in plot.bounds.left..plot.bounds.right || y !in plot.bounds.top..plot.bounds.bottom) return
                c.drawCircle(x, y, 7f, tint(theme.background, 255))
                c.drawCircle(x, y, 6f, pen(color, 3.5f))
            }
            dot(magnitude, point.gainDb, blue)
            dot(phase, point.degrees, red)
        }
    }
}

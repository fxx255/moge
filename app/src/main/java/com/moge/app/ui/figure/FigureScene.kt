package com.moge.app.ui.figure

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Picture
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.hypot

/** Drawing commands are prepared off the UI thread. A frame replays the static
 * plates and trims only the changing paths, never evaluating expressions or TeX. */
internal class FigureScene(
    val width: Float,
    val height: Float,
    val background: Int,
    val wide: Boolean,
    val parts: List<Part>,
) {
    enum class Phase(val delayMs: Int, val durationMs: Int) {
        FRAME(0, 130), FILL(120, 220), NODE(80, 180), STROKE(110, 365), LABEL(475, 175),
    }

    class Part(
        val key: String,
        val phase: Phase,
        val order: Int,
        val samples: Int = 0,
        val lengths: SampleLengths? = null,
        val draw: (Canvas, Float) -> Unit,
    )

    fun draw(canvas: Canvas, targetWidth: Float, targetHeight: Float, progress: (Part) -> Float) {
        if (targetWidth <= 0f || targetHeight <= 0f) return
        val save = canvas.save()
        try {
            canvas.clipRect(0f, 0f, targetWidth, targetHeight)
            canvas.drawColor(background)
            canvas.scale(targetWidth / width, targetHeight / height)
            for (part in parts) {
                val fraction = progress(part).coerceIn(0f, 1f)
                if (fraction > 0f) part.draw(canvas, fraction)
            }
        } finally { canvas.restoreToCount(save) }
    }
}

internal class FigureSceneBuilder(
    val width: Float, val height: Float, private val background: Int, private val wide: Boolean = false,
) {
    private val parts = mutableListOf<FigureScene.Part>()

    init { require(width.isFinite() && height.isFinite() && width > 0 && height > 0) }

    fun layer(
        key: String, phase: FigureScene.Phase, order: Int = 0,
        bounds: RectF = RectF(0f, 0f, width, height), draw: (Canvas) -> Unit,
    ) {
        val picture = Picture()
        val recording = picture.beginRecording(ceil(width).toInt(), ceil(height).toInt())
        try { draw(recording) } finally { picture.endRecording() }
        parts += FigureScene.Part(key, phase, order) { canvas, progress ->
            if (progress >= 1f) canvas.drawPicture(picture)
            else {
                val save = canvas.saveLayerAlpha(bounds, (255 * progress).toInt())
                canvas.drawPicture(picture)
                canvas.restoreToCount(save)
            }
        }
    }

    fun stroke(
        key: String, order: Int, path: Path, paint: Paint,
        clip: RectF? = null, mask: Path? = null, samples: Int = 0, lengths: SampleLengths? = null,
    ) {
        // Paint is reused by PlotDrawingScope; freeze its current color, width and dash pattern.
        val brush = Paint(paint)
        val measured = MeasuredStroke(path)
        parts += FigureScene.Part(key, FigureScene.Phase.STROKE, order, samples, lengths) { canvas, progress ->
            val save = canvas.save()
            if (clip != null) canvas.clipRect(clip)
            if (mask != null) canvas.clipPath(mask)
            canvas.drawPath(measured.prefix(progress), brush)
            canvas.restoreToCount(save)
        }
    }

    fun build() = FigureScene(width, height, background, wide, parts.toList())
}

/** PathMeasure trims by distance, not sample count. Record the cumulative distance
 * at each new point in this projection (also after a rescale), never in draw(). */
internal class SampleLengths(count: Int) {
    private val distances = FloatArray(count)

    fun segment(index: Int, dx: Float = 0f, dy: Float = 0f) {
        distances[index] = (if (index == 0) 0f else distances[index - 1]) + hypot(dx, dy)
    }

    fun fraction(count: Int): Float? {
        val total = distances.lastOrNull() ?: return null
        if (total <= 0f || !total.isFinite()) return null
        return distances.getOrNull(count - 1)?.div(total)
    }
}

/** Preserve discontinuities (e.g. a pole or an undefined interval). getSegment
 * operates on just one contour; starting a new one must never bridge the gap. */
internal class MeasuredStroke(private val path: Path) {
    private val measure = PathMeasure(path, false)
    private val segment = Path()
    private val total = run {
        var length = 0f
        do { length += measure.length } while (measure.nextContour())
        length
    }

    fun prefix(fraction: Float): Path {
        if (fraction >= 1f || total <= 0f || !total.isFinite()) return path
        segment.rewind()
        if (fraction <= 0f) return segment
        measure.setPath(path, false)
        var remaining = total * fraction
        do {
            val length = measure.length
            if (length > 0) measure.getSegment(0f, minOf(remaining, length), segment, true)
            remaining -= length
        } while (remaining > 0f && measure.nextContour())
        return segment
    }
}

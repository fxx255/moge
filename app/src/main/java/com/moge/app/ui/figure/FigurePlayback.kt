package com.moge.app.ui.figure

import android.graphics.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.ceil

/** Snapshot one timeline, never the preceding scene or its bitmaps. */
internal data class InkTrack(
    val startMs: Float, val durationMs: Int, val samples: Int = 0, val prefix: Float = 0f,
) {
    fun progress(time: Float): Float {
        val t = ((time - startMs) / durationMs).coerceIn(0f, 1f)
        return prefix + (1f - prefix) * t * t * (3f - 2f * t)
    }

    fun carry(elapsed: Float, nextSamples: Int, lengths: SampleLengths? = null): InkTrack {
        if (samples > 0 && nextSamples > samples) {
            // Only the appended edges need ink. A one-point prefix has no length.
            val share = lengths?.fraction(samples) ?: ((samples - 1f) / (nextSamples - 1))
            val drawn = progress(elapsed) * share
            return InkTrack((startMs - elapsed).coerceAtLeast(0f), 165, nextSamples, drawn)
        }
        return copy(startMs = startMs - elapsed, samples = nextSamples)
    }
}

/** Rebind by semantic part key. Appending a curve or a node must not rewind the
 * axes or earlier strokes, even if two SSE previews arrive during the same stroke. */
internal class FigurePlayback(
    val scene: FigureScene,
    previous: FigurePlayback?,
    animated: Boolean,
) {
    private val clock = Animatable(0f)
    private val tracks: Map<String, InkTrack> = scene.parts.associate { part ->
        val carried = previous?.carry(part)
        val stagger = if (part.phase == FigureScene.Phase.STROKE || part.phase == FigureScene.Phase.NODE)
            minOf(part.order, 6) * 19 else 0
        val delay = when {
            previous == null -> part.phase.delayMs + stagger
            part.phase == FigureScene.Phase.LABEL -> 140
            else -> 0
        }
        part.key to (carried ?: InkTrack(delay.toFloat(), part.phase.durationMs, part.samples))
    }
    private val endMs = if (!animated) 0 else tracks.values.maxOfOrNull {
        ceil(it.startMs + it.durationMs).toInt()
    }?.coerceIn(0, REVEAL_MS) ?: 0
    var finished by mutableStateOf(endMs == 0)
        private set

    private fun carry(part: FigureScene.Part): InkTrack? =
        tracks[part.key]?.carry(if (finished) REVEAL_MS.toFloat() else clock.value, part.samples, part.lengths)

    suspend fun play() {
        if (!finished) clock.animateTo(endMs.toFloat(), tween(endMs, easing = LinearEasing))
        finished = true
    }

    fun draw(canvas: Canvas, width: Float, height: Float) {
        val time = clock.value
        scene.draw(canvas, width, height) { part ->
            if (finished) 1f else tracks.getValue(part.key).progress(time)
        }
    }

    companion object { const val REVEAL_MS = 650 }
}

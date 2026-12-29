package com.moge.app.ui.figure

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Oreo cannot replay Picture on a hardware Canvas. Composite every plate into
 * one reusable software frame instead of allocating a bitmap per layer / tick.
 * Bound both pixel count and the longest dimension for tall diagrams on tablets.
 */
internal class LegacyInkBuffer {
    private var frame: Bitmap? = null
    private var exhausted = false
    private val software = Canvas()
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()

    fun draw(target: Canvas, width: Float, height: Float, ink: FigurePlayback) {
        if (exhausted || width <= 0f || height <= 0f) return
        val scale = minOf(1f, 3072f / maxOf(width, height), sqrt(1_600_000f / (width * height)))
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        val image = frame?.takeIf { it.width == w && it.height == h }
            ?: try {
                createBitmap(w, h).also {
                    frame = it
                    software.setBitmap(it)
                }
            } catch (_: OutOfMemoryError) {
                // The normal PNG loader can still replace this transient preview.
                exhausted = true
                software.setBitmap(null)
                frame = null
                return
            }
        ink.draw(software, w.toFloat(), h.toFloat())
        destination.set(0f, 0f, width, height)
        target.drawBitmap(image, null, destination, filter)
    }
}

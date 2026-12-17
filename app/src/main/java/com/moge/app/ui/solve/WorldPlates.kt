package com.moge.app.ui.solve

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.moge.app.R
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private fun chartScale(height: Float, wide: Boolean) = if (wide) height * .94f / 720 else height / 844

@Composable
internal fun CelestialMap(dark: Boolean, wide: Boolean, phase: FloatState?) {
    // The engraved plate is an alpha mask of the approved SVG. Tint it once per draw, not per star.
    val chart = ImageBitmap.imageResource(R.drawable.world_atlas)
    val accent = MaterialTheme.colorScheme.secondary
    val brass = ColorFilter.tint(accent)
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        drawRect(if (dark) Brush.radialGradient(listOf(Color(0xFF1F3A5B), Color(0xFF0B1932), Color(0xFF050D1F)),
            center = Offset(.3f * w, .6f * h), radius = h * .78f)
        else Brush.radialGradient(listOf(Color(0xFFFBFCFF), Color(0xFFEBF0F9), Color(0xFFDCE7F5)), radius = h * .66f))
        val scale = chartScale(h, wide)
        val width = (1020 * scale).roundToInt(); val height = (844 * scale).roundToInt()
        drawImage(chart, dstSize = IntSize(width, height),
            dstOffset = IntOffset(((w - width) / 2).roundToInt(), ((h - height) / 2).roundToInt()),
            colorFilter = brass, filterQuality = FilterQuality.Medium)
        if (wide) {
            val sky = if (dark) Color(0xFF0B1932) else Color(0xFFEBF0F9)
            drawRect(Brush.verticalGradient(0f to sky, .07f to sky, .16f to sky.copy(alpha = 0f),
                .84f to sky.copy(alpha = 0f), .97f to sky))
        }
    }
    if (phase == null) return
    Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
        // Follow the engraved rings without rotating the labels or crossing the greeting.
        val unit = chartScale(size.height, wide)
        val turn = phase.floatValue * FullTurn
        fun satellite(orbit: Int, angle: Float, radius: Float) {
            for (i in 18 downTo 0) {
                val theta = angle - i * .014f
                val point = center + Offset(cos(theta), sin(theta)) * (unit * orbit)
                val fade = 1f - i / 19f
                drawCircle(accent, unit * radius * fade, point, alpha = fade * .75f)
                if (i == 0) {
                    drawCircle(accent, unit * radius * 2.4f, point, alpha = .17f)
                    drawCircle(if (dark) Color.White else accent, unit * radius * .8f, point)
                }
            }
        }
        satellite(168, turn - .7f, 3.6f)
        satellite(256, turn + 2.4f, 2.8f)
    }
}

@Composable
internal fun CompositionPoster(dark: Boolean, wide: Boolean, phase: FloatState?) {
    val ink = MaterialTheme.colorScheme.onBackground
    val blue = if (dark) Color(0xFF4C64EE) else Color(0xFF244AC2)
    val red = if (dark) Color(0xFFFC573D) else Color(0xFFE14428)
    val gold = if (dark) Color(0xFFFFBF1B) else Color(0xFFFFCA27)
    val stripeX = if (wide) .557f else .644f
    val stripeY = if (wide) .697f else .796f
    fun posterUnit(w: Float, h: Float) = if (wide) minOf(w / 960, h / 720) else minOf(w / 390, h / 844)
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val unit = posterUnit(w, h)
        val top = if (wide) h * .157f else h * .523f
        val x = if (wide) w * .448f else 0f
        val seam = if (wide) w * .779f else w * .644f
        val base = if (wide) h * .822f else h * .87f
        val radius = seam - x
        drawArc(blue, 0f, 90f, true, Offset(x - radius, top - radius), Size(radius * 2, radius * 2))
        drawRect(gold, Offset(seam, top), Size(w - seam, base - top))
        val corner = w - seam
        drawArc(ink, 90f, 90f, true, Offset(seam, top - corner), Size(corner * 2, corner * 2))
        val disk = if (wide) Offset(seam, h * .696f) else Offset(w * .936f, h * .27f)
        drawCircle(red, unit * (if (wide) 174 else 127), disk)
        val triangle = disk + Offset(if (wide) 31 * unit else -36 * unit, if (wide) 0f else -5 * unit)
        drawPath(Path().apply {
            moveTo(triangle.x, triangle.y - unit * 51); lineTo(triangle.x, triangle.y + unit * 51)
            lineTo(triangle.x - unit * (if (wide) 55 else 46), triangle.y); close()
        }, ink)
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer {
        transformOrigin = TransformOrigin(stripeX, stripeY)
        rotationZ = 7f * sin((phase?.floatValue ?: 0f) * FullTurn)
    }) {
        val unit = posterUnit(size.width, size.height)
        val stripe = Offset(stripeX * size.width, stripeY * size.height)
        val r = unit * (if (wide) 145 else 118)
        clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(stripe, r)) }) {
            rotate(42f, stripe) {
                for (i in -18..18) {
                    val from = stripe + Offset(9 * unit * i, -r)
                    drawLine(ink, from, from + Offset(0f, 2 * r), 3.2f * unit)
                }
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val unit = posterUnit(w, h)
        drawCircle(red, (if (wide) 142 else 139) * unit,
            if (wide) Offset(0f, h * .825f) else Offset(-62 * unit, h * .839f))
        val rules = if (wide) listOf(.157f, .824f) else listOf(.486f, .845f)
        for (line in rules) drawLine(ink, Offset(24 * unit, line * h), Offset(w, line * h), unit * 1.6f)
    }
}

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
import kotlin.math.sin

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
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
        val w = size.width
        val h = size.height
        val unit = posterUnit(w, h)
        val beat = (phase?.floatValue ?: 0f) * FullTurn
        val rise = 7f * unit * sin(beat)
        val disk = if (wide) Offset(w * .779f, h * .696f + rise) else Offset(w * .936f, h * .27f + rise)
        drawCircle(red, unit * (if (wide) 174 else 127), disk)
        val inset = (if (wide) 31f else -36f) + 5.5f * sin(beat * 2f)
        val triangle = disk + Offset(inset * unit, if (wide) 0f else -5 * unit)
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

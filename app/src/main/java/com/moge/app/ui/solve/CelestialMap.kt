package com.moge.app.ui.solve

import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.Dp
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val constellations = listOf(
    Offset(-125f, -302f), Offset(-89f, -261f), Offset(-72f, -227f), Offset(-29f, -252f),
    Offset(-2f, -228f), Offset(37f, -232f), Offset(86f, -294f), Offset(142f, -304f),
    Offset(-161f, 269f), Offset(-112f, 262f), Offset(-77f, 306f), Offset(-48f, 268f),
    Offset(-13f, 287f), Offset(62f, 250f), Offset(91f, 287f), Offset(133f, 270f),
)

private const val DialSize = 620f

@Composable
internal fun BoxWithConstraintsScope.CelestialMap(dark: Boolean, wide: Boolean, phase: FloatState?) {
    val brass = MaterialTheme.colorScheme.secondary
    val sky = if (dark) Color(0xFF0B1932) else Color(0xFFEBF0F9)
    val unit = maxHeight / (if (wide) 720f / .94f else 844f)
    val diameter = unit * DialSize
    val line = remember { Stroke(.72f) }
    val dots = remember { dashed(.75f, 1f, 3f) }
    val glints = remember(wide) {
        val random = Random(47)
        List(if (wide) 36 else 20) {
            val sign = if (it % 2 == 0) -1 else 1
            Offset((random.nextFloat() - .5f) * (if (wide) 1080f else 400f),
                sign * (117f + random.nextFloat() * 222f))
        }
    }
    val saturn = remember {
        Path().apply {
            moveTo(-27f, -6f)
            cubicTo(-71f, -3f, -40f, 7f, 0f, 7f)
            cubicTo(40f, 7f, 71f, -3f, 27f, -6f)
            moveTo(-27f, -3f)
            cubicTo(-63f, 0f, -39f, 4f, 0f, 4f)
            cubicTo(39f, 4f, 63f, 0f, 27f, -3f)
        }
    }
    val corona = remember {
        Path().apply {
            repeat(24) { i ->
                val angle = FullTurn * i / 24
                val r = if (i % 3 == 0) 27f else 21f
                moveTo(17f * sin(angle), 17f * cos(angle))
                lineTo(r * sin(angle), r * cos(angle))
            }
        }
    }
    val flare = remember {
        Path().apply {
            moveTo(0f, -1f)
            quadraticTo(.12f, -.12f, 1f, 0f)
            quadraticTo(.12f, .12f, 0f, 1f)
            quadraticTo(-.12f, .12f, -1f, 0f)
            quadraticTo(-.12f, -.12f, 0f, -1f)
        }
    }

    // Fixed sky, fine dust and the two orbital paths share a display list.
    Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
        val w = size.width
        val h = size.height
        drawRect(if (dark) Brush.radialGradient(listOf(Color(0xFF1F3A5B), sky, Color(0xFF050D1F)),
            center = Offset(.3f * w, .6f * h), radius = h * .78f)
        else Brush.radialGradient(listOf(Color(0xFFFBFCFF), sky, Color(0xFFDCE7F5)), radius = h * .66f))
        val zoom = unit.toPx()
        val span = (w / zoom + 12).coerceAtMost(2400f)
        starChart(zoom) {
            val stars = Random(5)
            repeat(span.toInt()) { i ->
                val p = Offset((stars.nextFloat() - .5f) * span, stars.nextFloat() * 900f - 450f)
                if (p.getDistanceSquared() > 104f * 104f) {
                    if (i % 26 == 0) sparkle(flare, p, 2f + stars.nextFloat() * 3f, brass, .59f)
                    else drawCircle(brass, .21f + stars.nextFloat() * .86f, p, alpha = .2f + stars.nextFloat() * .52f)
                }
            }
            fun orbit(rx: Float, ry: Float, style: Stroke, opacity: Float) =
                drawOval(brass, Offset(-rx, -ry), Size(2 * rx, 2 * ry), opacity, style)
            rotate(24f, Offset.Zero) {
                orbit(151f, 278f, line, .73f)
                orbit(148f, 278f, line, .33f)
            }
            rotate(-42f, Offset.Zero) {
                orbit(343f, 123f, line, .72f)
                orbit(335f, 129f, dashed(.62f, 1f, 4f), .62f)
            }
            for (i in 1 until constellations.size) {
                if (i != 8) drawLine(brass, constellations[i - 1], constellations[i], .76f, alpha = .85f)
            }
            drawLine(brass, Offset(-50f, 38f), Offset(-13f, 38f), .84f)
            drawLine(brass, Offset(13f, 38f), Offset(50f, 38f), .84f)
            sparkle(flare, Offset(0f, 38f), 9f, brass, 1f)
        }
    }

    // Never clip a dial to the phone's width before rotating it.
    val dial = Modifier.align(Alignment.Center).requiredSize(diameter)
    Dial(dial, diameter, brass, outer = true, phase)
    Dial(dial, diameter, brass, outer = false, phase)

    Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
        val turn = (phase?.floatValue ?: 0f) * FullTurn
        starChart(unit.toPx()) {
            // Same transforms as the ellipses. Only their parametric angle changes.
            rotate(24f, Offset.Zero) {
                satellite(brass, sky, 151f, 278f, turn * 9 - 2.45f, 4.8f)
            }
            rotate(-42f, Offset.Zero) {
                satellite(brass, sky, 343f, 123f, 2.26f - turn * 6, 5.8f)
            }
            glints.forEachIndexed { i, point ->
                val glow = .5f + .5f * sin(turn * (36 + i % 4 * 6) + i * 2.3f)
                sparkle(flare, point, 1.2f + 2.3f * glow, brass, .24f + glow * .62f)
            }
            constellations.forEachIndexed { i, point ->
                val pulse = .5f + .5f * sin(turn * (45 + i % 3 * 5) - i * 1.24f)
                val r = if (i % 3 == 0) 8f else 4f
                drawCircle(sky, r * .55f, point)
                drawCircle(brass, r * .49f, point, style = line)
                drawCircle(brass, r * (1 + .7f * pulse), point, alpha = .11f * pulse)
                sparkle(flare, point, r * (.86f + .61f * pulse), brass, .7f + pulse * .3f)
            }
            translate(100f, -166f) {
                rotate(-29f + 4.8f * sin(turn * 24f), Offset.Zero) {
                    planet(28f, brass, sky, line)
                    drawPath(saturn, brass, .87f + .13f * cos(turn * 60), line)
                }
            }
            translate(-103f, 139f) {
                rotate(-8f * sin(turn * 20), Offset.Zero) {
                    planet(18f, brass, sky, line)
                    drawCircle(brass, 22f, Offset.Zero, .83f + .17f * sin(turn * 60), dots)
                }
            }
            translate(0f, -68f) {
                rotate(turn * 8 * 360 / FullTurn, Offset.Zero) {
                    drawPath(corona, brass, style = line)
                }
                drawCircle(brass, 14f, Offset.Zero)
                drawCircle(sky, 11f, Offset(2.3f, -2.3f))
                drawCircle(brass, 14f, Offset.Zero, style = line)
            }
        }
    }
}

private inline fun DrawScope.starChart(unit: Float, body: DrawScope.() -> Unit) {
    translate(center.x, center.y) { scale(unit, Offset.Zero, body) }
}

private fun dashed(width: Float, dash: Float, gap: Float) =
    Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap)))

@Composable
private fun Dial(modifier: Modifier, diameter: Dp, brass: Color, outer: Boolean, phase: FloatState?) {
    // Cache the dense paths and hour labels, then rotate the hardware layer independently.
    Spacer(modifier.graphicsLayer {
        rotationZ = (phase?.floatValue ?: 0f) * if (outer) 1080f else -1440f
        compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithCache {
        val zoom = diameter.toPx() / DialSize
        val face = Path()
        val radius = if (outer) 305f else 197f
        val ticks = if (outer) 144 else 360
        val radii = if (outer) listOf(197, 200, 256, 262, 295, 306) else listOf(114, 120, 168, 173)
        for (r in radii) face.addOval(Rect(Offset.Zero, r.toFloat()))
        repeat(ticks) { i ->
            val angle = FullTurn * i / ticks
            val x = sin(angle)
            val y = -cos(angle)
            val inner = radius - when { i % 15 == 0 -> 14f; i % 5 == 0 -> 8f; else -> 3f }
            face.moveTo(x * radius, y * radius)
            face.lineTo(x * inner, y * inner)
        }
        repeat(12) { i ->
            val angle = FullTurn * (i + .5f) / 12
            val a = if (outer) 197f else 120f
            val b = if (outer) 256f else 168f
            face.moveTo(a * sin(angle), a * cos(angle))
            face.lineTo(b * sin(angle), b * cos(angle))
        }
        val needle = Path().apply {
            moveTo(0f, -120f); lineTo(-3f, -131f); lineTo(0f, -141f); lineTo(3f, -131f); close()
        }
        val line = Stroke(.74f)
        val dashed = if (outer) dashed(.8f, 2f, 6f) else dashed(.8f, 1f, 5f)
        val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = brass.copy(alpha = .87f).toArgb()
            typeface = Typeface.SERIF
            textSize = 10f
            letterSpacing = .14f
            textAlign = android.graphics.Paint.Align.CENTER
        }
        onDrawBehind {
            starChart(zoom) {
                drawPath(face, brass, alpha = .57f, style = line)
                drawCircle(brass, if (outer) 246f else 135f, Offset.Zero, .76f, dashed)
                repeat(12) { i ->
                    rotate(i * 30f, Offset.Zero) {
                        if (outer) drawIntoCanvas {
                            it.nativeCanvas.drawText((i * 2).toString().padStart(2, '0') + "ʰ", 0f, -211f, text)
                        } else {
                            drawPath(needle, brass, style = line)
                            drawCircle(brass, 1.8f, Offset(0f, -149f))
                        }
                    }
                }
            }
        }
    })
}

private fun DrawScope.sparkle(path: Path, point: Offset, radius: Float, ink: Color, opacity: Float) {
    translate(point.x, point.y) { scale(radius, Offset.Zero) { drawPath(path, ink, opacity) } }
}

private fun DrawScope.satellite(ink: Color, sky: Color, rx: Float, ry: Float, angle: Float, radius: Float) {
    val p = Offset(rx * cos(angle), ry * sin(angle))
    drawCircle(ink, 2f * radius, p, alpha = .18f)
    drawCircle(sky, radius + 1.1f, p)
    drawCircle(ink, radius, p)
}

private fun DrawScope.planet(radius: Float, brass: Color, sky: Color, line: Stroke) {
    drawCircle(sky, radius, Offset.Zero)
    rotate(-32f, Offset.Zero) {
        for (i in -14..14) {
            val x = i * 2.2f
            if (kotlin.math.abs(x) < radius) {
                val y = kotlin.math.sqrt(radius * radius - x * x)
                drawLine(brass, Offset(x, -y), Offset(x, y), .8f, alpha = .78f)
            }
        }
    }
    drawCircle(brass, radius, Offset.Zero, style = line)
}

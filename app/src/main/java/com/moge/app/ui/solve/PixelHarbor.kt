package com.moge.app.ui.solve

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.moge.app.R
import kotlin.math.sin
import kotlin.random.Random

// Both 626 x 1254 plates have the same coastline. Keep all drawing, including
// the reflections, in their coordinate system. Negative x is open sea.
private const val Horizon = 866f
private const val LandscapeTop = 340f
private const val LandscapeBottom = 1194f
private const val HarborHeight = LandscapeBottom - LandscapeTop
private const val DistantShoreWidth = 180f

private fun sunPosition(left: Float) = (-left * .65f).toInt()

@Composable
internal fun PixelHarbor(dark: Boolean, phase: FloatState?) {
    val port = ImageBitmap.imageResource(if (dark) R.drawable.world_port_night else R.drawable.world_port_day)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        if (width <= 0 || height <= 0) return@BoxWithConstraints
        val fitWidth = width / port.width
        val zoom = fitWidth.coerceIn(height / port.height, height / HarborHeight)
        val extra = if (zoom == fitWidth) 0f else width / zoom - port.width
        // Centre the phone crop while keeping the lighthouse clear of the right edge.
        val left = if (extra > 0f) extra else minOf(extra * .5f, extra + 40f)
        val top = (port.height - height / zoom) * LandscapeTop / (port.height - HarborHeight)
        val waves = remember(left) { harborWaves(left) }
        val ripples = remember(left) { if (left > 0f) seaTexture(left) else emptyList() }

        Canvas(Modifier.matchParentSize()) {
            scale(zoom, pivot = Offset.Zero) {
                translate(left, -top) {
                    if (left > 0f) panorama(port, left, dark, ripples)
                    else drawImage(port, srcSize = IntSize(port.width, port.height), filterQuality = FilterQuality.None)
                }
            }
        }
        // Only this layer reads the clock. The coast, greeting and input stay still.
        Canvas(Modifier.matchParentSize().graphicsLayer { }) {
            val angle = (phase?.floatValue ?: 0f) * FullTurn
            scale(zoom, pivot = Offset.Zero) {
                translate(left, -top) {
                    val water = if (dark) Color(0xFF6596FF) else Color(0xFF80FAFF)
                    val light = if (dark) Color(0xFFFFCF65) else Color(0xFFFFFADC)
                    for (wave in waves) {
                        val swell = sin(angle * wave.speed + wave.phase)
                        val length = wave.length * (1f + .5f * swell)
                        drawRect(if (wave.reflection) light else water,
                            Offset(wave.x + swell * 4 - length / 2, wave.y),
                            Size(length, wave.thickness), alpha = wave.alpha * (.64f + .36f * swell))
                    }
                }
            }
        }
    }
}

private fun DrawScope.panorama(port: ImageBitmap, left: Float, dark: Boolean, ripples: List<Path>) {
    val sky = if (dark) listOf(Color(0xFF1C1387), Color(0xFF251BA0), Color(0xFF544DE3))
        else listOf(Color(0xFF1F89FF), Color(0xFF2F97FD), Color(0xFFA6D2FF))
    val sea = if (dark) listOf(Color(0xFF122BB4), Color(0xFF02298A), Color(0xFF00389C))
        else listOf(Color(0xFF1088E4), Color(0xFF028FC8), Color(0xFF05ADBE))
    drawRect(Brush.verticalGradient(sky, 510f, Horizon), Offset(-left, 0f), Size(left + 128, Horizon))
    drawRect(Brush.verticalGradient(sea, Horizon, LandscapeBottom), Offset(-left, Horizon), Size(left + 32, 390f))

    ripples.forEachIndexed { index, path ->
        val color = if (index % 3 == 0) Color(0xFF061F65) else Color(0xFF9BEAFF)
        drawPath(path, color, alpha = (index / 3 + 1) * if (dark) .04f else .07f)
    }
    if (left > DistantShoreWidth) distantShore(port, left)

    // Join the plate to the open sky and water before drawing the moving highlights.
    val bounds = Rect(0f, LandscapeTop, port.width.toFloat(), LandscapeBottom)
    drawContext.canvas.withSaveLayer(bounds, Paint()) {
        drawImage(port, srcSize = IntSize(port.width, port.height), filterQuality = FilterQuality.None)
        val fade = listOf(Color.Transparent, Color.White)
        drawRect(Brush.horizontalGradient(fade, endX = 118f), Offset(-2f, 0f), Size(124f, Horizon), blendMode = BlendMode.DstIn)
        drawRect(Brush.horizontalGradient(fade, endX = 28f), Offset(-2f, Horizon), Size(34f, 390f), blendMode = BlendMode.DstIn)
    }
}

private fun DrawScope.distantShore(port: ImageBitmap, left: Float) {
    // Restore the sun / moon and the small cloud that are above the landscape crop.
    val sun = sunPosition(left)
    drawContext.canvas.withSaveLayer(Rect(sun - 32f, 451f, sun + 32f, 515f), Paint()) {
        drawImage(port, IntOffset(151, 248), IntSize(64, 64), IntOffset(sun - 32, 451),
            filterQuality = FilterQuality.None)
        drawRect(Brush.radialGradient(.72f to Color.White, 1f to Color.Transparent,
            center = Offset(sun.toFloat(), 483f), radius = 32f), Offset(sun - 32f, 451f), Size(64f, 64f),
            blendMode = BlendMode.DstIn)
    }
    if (left > 320f) drawImage(port, IntOffset(373, 235), IntSize(128, 40),
        IntOffset((-left * .29f).toInt() - 64, 475), blendMode = BlendMode.Lighten, filterQuality = FilterQuality.None)
    // A second, more distant bank of clouds and islands on the far horizon.
    val island = (-left * .94f).toInt()
    drawContext.canvas.withSaveLayer(Rect(island.toFloat(), 750f, island + 190f, Horizon), Paint()) {
        drawImage(port, IntOffset(0, 647), IntSize(222, 219), IntOffset(island, 750), IntSize(190, 116),
            filterQuality = FilterQuality.None)
        drawRect(Brush.horizontalGradient(0f to Color.Transparent, .3f to Color.White,
            .7f to Color.White, 1f to Color.Transparent, startX = island.toFloat(), endX = island + 190f),
            Offset(island - 2f, 748f), Size(194f, 120f), blendMode = BlendMode.DstIn)
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White), 750f, 808f),
            Offset(island - 2f, 748f), Size(194f, 120f), blendMode = BlendMode.DstIn)
    }
}

// Batch the fixed surface detail by color and opacity instead of issuing a draw per dash.
private fun seaTexture(left: Float): List<Path> {
    val random = Random(47)
    val paths = List(12) { Path() }
    repeat((left.toInt() + 20).coerceAtMost(1500) * 3) {
        val y = random.nextInt(Horizon.toInt() + 1, LandscapeBottom.toInt())
        val length = random.nextInt(3, 12 + (y - Horizon.toInt()) / 15)
        val start = Offset(20f - (left + 20) * random.nextFloat(), y.toFloat())
        paths[random.nextInt(paths.size)].addRect(Rect(start, Size(length.toFloat(), 2f)))
    }
    return paths
}

private data class Wave(
    val x: Float, val y: Float, val length: Float, val thickness: Float,
    val speed: Int, val phase: Float, val alpha: Float, val reflection: Boolean,
)

private fun harborWaves(left: Float): List<Wave> = buildList {
    val random = Random(91)
    fun patch(x: Int, y: Int, width: Int, height: Int, count: Int, reflection: Boolean = false) {
        repeat(count) {
            add(Wave(x + random.nextFloat() * width, y + random.nextInt(height).toFloat(),
                random.nextInt(4, 17).toFloat(), random.nextInt(1, 4).toFloat(),
                random.nextInt(2, 6), random.nextFloat() * 6.28f, random.nextFloat() * .55f + .4f, reflection))
        }
    }
    // Water between the hulls, below the lamps and in front of the pier.
    patch(12, 870, 70, 18, 6)
    patch(105, 870, 22, 67, 14, reflection = true)
    patch(10, 928, 26, 45, 6)
    patch(15, 1040, 60, 120, 22)
    patch(60, 1040, 23, 61, 12, reflection = true)
    patch(216, 1034, 65, 95, 14)
    patch(232, 1035, 18, 90, 12, reflection = true)
    patch(303, 1076, 98, 45, 12)
    patch(17, 1173, 123, 44, 12)
    if (left > 0f) patch(-left.toInt(), 869, left.toInt(), 316, (left / 6).toInt().coerceAtMost(250))
    if (left > DistantShoreWidth) patch(sunPosition(left) - 17, 869, 34, 245, 48, reflection = true)
}

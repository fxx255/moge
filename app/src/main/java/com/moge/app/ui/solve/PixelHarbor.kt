package com.moge.app.ui.solve

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun PixelHarbor(
    modifier: Modifier, layers: ImageBitmap, plate: PlateProjection, dark: Boolean, phase: FloatState?,
) {
    val waves = remember(plate.wide) { harborWaves(plate.wide) }
    val water = if (dark) Color(0xFF6596FF) else Color(0xFF80FAFF)
    val light = if (dark) Color(0xFFFFCF65) else Color(0xFFFFFADC)
    if (!plate.wide) {
        Canvas(modifier) {
            plate.portrait(this) {
                // Restore the sky and the water under the three moving sprites.
                fragment(layers, 0, 0, 110, 140, 24, 901, FilterQuality.None)
                fragment(layers, 220, 0, 155, 64, 360, 215, FilterQuality.None)
                if (dark) fragment(layers, 0, 140, 299, 102, 230, 471, FilterQuality.None)
            }
        }
    }
    Canvas(modifier.graphicsLayer { }) {
        val angle = (phase?.floatValue ?: 0f) * FullTurn
        plate.portrait(this) {
            val cloud = if (plate.wide) -310 else 360
            val drift = 2 * (sin(angle) * 28).roundToInt()
            fragment(layers, 220, 64, 155, 64, cloud + drift, if (plate.wide) 410 else 215, FilterQuality.None)
            if (dark) lighthouse(angle)
            for (wave in waves) {
                val swell = sin(angle * wave.speed + wave.phase)
                val length = (wave.length * (1f + .5f * swell)).roundToInt().toFloat()
                val x = (wave.x + swell * 4 - length / 2).roundToInt().toFloat()
                drawRect(if (wave.reflection) light else water, Offset(x, wave.y),
                    Size(length, wave.thickness), alpha = wave.alpha * (.64f + .36f * swell))
            }
            val dx = 2 * (1.7f * sin(angle * 2)).roundToInt()
            val dy = 2 * (1.5f * sin(angle * 4)).roundToInt()
            fragment(layers, 110, 0, 110, 140, 24 + dx, 901 + dy, FilterQuality.None)
        }
    }
}

/** Stepped scan lines, not a smooth spotlight. The beam always pivots at the lantern. */
private fun DrawScope.lighthouse(angle: Float) {
    val sweep = sin(angle * 2)
    val intensity = .71f + .29f * sin(angle * 2 + 1.4f)
    val glow = Color(0xFFFFDB78)
    for (i in 0 until 96) {
        val t = i / 96f
        val x = 527f - 3f * i
        val y = 525f + 3f * (sweep * t * 17f).roundToInt()
        val r = 6f + 3f * (t * 12f).roundToInt()
        drawRect(glow, Offset(x, y - r), Size(3f, 2f * r), alpha = .76f * intensity * (1 - t))
        if (i > 47) {
            val scatter = ((i * 37) % 23 - 11) * 6f
            drawRect(glow, Offset(x, y + scatter), Size(3f, 3f), alpha = intensity * (1f - t))
        }
        if (i < 63) {
            drawRect(Color(0xFFFFF3B2), Offset(x, y - 3f), Size(3f, 6f),
                alpha = .65f * intensity * (1 - i / 63f))
        }
    }
    drawRect(glow, Offset(529f, 516f), Size(35f, 17f), alpha = .28f * intensity)
}

private data class Wave(
    val x: Float, val y: Float, val length: Float, val thickness: Float,
    val speed: Int, val phase: Float, val alpha: Float, val reflection: Boolean,
)

private fun harborWaves(wide: Boolean): List<Wave> = buildList {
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
    if (wide) {
        patch(-809, 869, 800, 316, 155)
        patch(-488, 869, 34, 245, 48, reflection = true)
    }
}

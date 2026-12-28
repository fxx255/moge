package com.moge.app.ui.solve

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun GardenLights(
    modifier: Modifier, layers: ImageBitmap, plate: PlateProjection, dark: Boolean, phase: FloatState?,
) {
    val fernX = if (dark) 315 else 139
    val fernY = if (dark) 916 else 797
    val bugX = if (dark) 694 else 649
    val bugY = if (dark) 733 else 532
    Spacer(modifier.drawBehind {
        plate.portrait(this) {
            fragment(layers, 0, 0, 210, 256, fernX, fernY)
            if (!plate.wide) fragment(layers, 0, 256, 110, 114, bugX, bugY)
        }
    })
    Spacer(modifier.graphicsLayer { }.drawWithCache {
        val wide = plate.wide
        val unit = minOf(size.width / 390, size.height / 560, 1.5.dp.toPx())
        val glow = Brush.radialGradient(
            listOf(Color(0xCCFFF598), Color(0x44FFDC4A), Color.Transparent),
            center = Offset.Zero, radius = 12 * unit,
        )
        val leaf = Path().apply {
            moveTo(-8 * unit, 0f)
            quadraticTo(0f, -7 * unit, 8 * unit, 0f)
            quadraticTo(0f, 7 * unit, -8 * unit, 0f)
            close()
        }
        onDrawBehind {
            val progress = phase?.floatValue ?: 0f
            val angle = progress * FullTurn
            plate.portrait(this) {
                val anchor = Offset(fernX + 196f, fernY + if (dark) 51f else 68f)
                val wind = 1.7f * sin(angle * 2) + .52f * sin(angle * 5)
                rotate(wind, anchor) { fragment(layers, 210, 0, 210, 256, fernX, fernY) }
            }
            val insectX = if (wide) 1082 else bugX
            val insectY = if (wide) 108 else bugY
            plate.onPlate(this) {
                translate(9f * sin(angle), 8f * sin(angle * 3)) {
                    val body = Offset(insectX + 52f, insectY + 75f)
                    rotate(5f * sin(angle * 2), body) {
                        // Pin the wing to the abdomen. Alternate two quicker beats and a glide.
                        val flap = (.5f - .5f * cos(angle * 11)) * (.61f + .39f * cos(angle * 3))
                        scale(1f - .13f * flap, 1f - .39f * flap, body) {
                            fragment(layers, 110, 256, 110, 114, insectX, insectY)
                        }
                    }
                }
            }
            if (phase == null) return@onDrawBehind
            if (dark) {
                // Independent little pools of light around the ferns.
                for (i in 0..8) {
                    val pulse = .5f + .5f * sin(angle * (2 + i % 3) + i * 2.4f)
                    val x = (if (wide) .55f + i * .048f else .18f + i * .085f) + .038f * sin(angle + i * 4f)
                    val y = .46f + (i * 7 % 9) * .037f + .048f * cos(angle * 2 + i)
                    translate(x * size.width, y * size.height) {
                        drawCircle(glow, 12 * unit, Offset.Zero, alpha = pulse)
                        drawCircle(Color(0xFFFFFAC9), (1 + pulse) * unit, Offset.Zero, alpha = pulse)
                    }
                }
            } else {
                // Staggered leaves disappear into the foliage before wrapping.
                for (i in 0..2) {
                    val t = (progress + i / 3f) % 1f
                    val swing = t * FullTurn * 2 + i
                    val x = if (wide) .89f - .31f * t + .05f * sin(swing) else .81f - .49f * t + .085f * sin(swing)
                    val y = (if (wide) .14f else .35f) + (if (wide) .64f else .43f) * t
                    translate(x * size.width, y * size.height) {
                        rotate(35f * cos(swing) - 30f, Offset.Zero) {
                            val color = if (i == 1) Color(0xFFAA7028) else Color(0xFF6E862C)
                            drawPath(leaf, color, alpha = .72f * sin(t * FullTurn / 2))
                            drawLine(Color(0xFFFFE6A9), Offset(-7 * unit, 0f), Offset(4 * unit, 0f),
                                .8f * unit, alpha = sin(t * FullTurn / 2))
                        }
                    }
                }
            }
        }
    })
}

@Composable
internal fun TideHighlights(
    modifier: Modifier, layers: ImageBitmap, plate: PlateProjection, dark: Boolean, phase: FloatState?,
) {
    if (phase == null) return
    val dropX = if (dark) 296 else 307
    val dropY = if (dark) 750 else 747
    Spacer(modifier.drawBehind {
        plate.portrait(this) { fragment(layers, 0, 0, 72, 72, dropX, dropY) }
    })
    Spacer(modifier.clipToBounds().graphicsLayer { }.drawWithCache {
        val caustic = Brush.radialGradient(
            listOf(Color.White, Color(0x8878F1FF), Color.Transparent),
            center = Offset.Zero, radius = 46f,
        )
        fun curve(block: Path.() -> Unit) = PathMeasure().apply { setPath(Path().apply(block), false) }
        val crest = curve {
            if (dark) {
                moveTo(201f, 826f)
                cubicTo(84f, 729f, 202f, 507f, 591f, 468f)
            } else {
                moveTo(217f, 811f)
                cubicTo(94f, 675f, 299f, 501f, 592f, 470f)
            }
        }
        val curl = curve {
            moveTo(134f, 927f)
            cubicTo(396f, 919f, 484f, 745f, 378f, 692f)
        }
        val segment = Path()
        val reflection = Color(if (dark) 0xFF82F5FF else 0xFFAAF6FF)
        val halo = Stroke(10f, cap = StrokeCap.Round)
        val line = Stroke(2.5f, cap = StrokeCap.Round)
        onDrawBehind {
            val progress = phase.floatValue
            fun glint(path: PathMeasure, t: Float) {
                val light = sin(t * FullTurn / 2).coerceIn(0f, 1f)
                val tip = path.length * t
                segment.reset()
                path.getSegment((tip - 68f).coerceAtLeast(0f), tip, segment)
                drawPath(segment, reflection, alpha = light * .32f, style = halo)
                drawPath(segment, Color.White, alpha = light * .92f, style = line)
                val p = path.getPosition(tip)
                drawCircle(Color.White, light * 4f, p)
                drawLine(Color.White, p - Offset(0f, 11f), p + Offset(0f, 11f), 1.6f, alpha = light)
            }
            val angle = progress * FullTurn
            plate.portrait(this) {
                translate(3f * sin(angle * 2), 7f * sin(angle * 3)) {
                    fragment(layers, 72, 0, 72, 72, dropX, dropY)
                }
                for (i in 0..5) {
                    val pulse = .5f + .5f * sin(angle * 2 + i * 1.73f)
                    val x = 36f + 99f * i + 48f * sin(angle + i)
                    val y = 947f + 45f * cos(angle * 2 + i) + 27f * (i % 3)
                    translate(x, y) {
                        rotate(-24f, Offset.Zero) {
                            scale(1.6f, .31f + .35f * pulse, Offset.Zero) {
                                drawCircle(caustic, 46f, Offset.Zero, alpha = .37f * pulse)
                            }
                        }
                    }
                }
                glint(crest, (progress * 2f) % 1f)
                glint(curl, (progress * 2f + .46f) % 1f)
            }
        }
    })
}

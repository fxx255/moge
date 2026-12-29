package com.moge.app.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Keep the default paper's indicator and sizing. A still glyph is not a percentage. */
@Composable
internal fun GenerationProgress(defaultSize: Dp) {
    val world = MogeTheme.world
    if (world == null) {
        val modifier = Modifier.size(defaultSize)
        if (MogeTheme.decorativeMotion) CircularProgressIndicator(modifier, strokeWidth = 2.dp)
        else CircularProgressIndicator(
            progress = { .65f },
            modifier = modifier.clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
            strokeWidth = 2.dp,
        )
        return
    }
    val active = LocalPaperPageMotion.current.active
    val clock = rememberWorldPhase(world, active, if (world == World.Port) 1200L else 2400L)
    val colors = MaterialTheme.colorScheme
    val ink = colors.primary
    val dark = MogeTheme.paper.isChalk
    val width = if (world == World.Tide) 36.dp else 24.dp
    Spacer(Modifier.size(width, 22.dp).progressSemantics().testTag("world-progress").drawWithCache {
        val leaf = Path().apply {
            moveTo(0f, 0f)
            cubicTo(-2.5f, -5f, -6f, -6f, -10f, -6f)
            cubicTo(-9f, -2f, -6f, 1f, 0f, 0f)
        }
        val lens = Brush.horizontalGradient(
            listOf(ink.copy(.72f), colors.surface, ink.copy(.66f)), -7f, 7f,
        )
        val unit = 1.dp.toPx()
        onDrawBehind {
            val phase = clock?.floatValue ?: 0f
            val t = phase * (2 * PI).toFloat()
            val pulse = .5f + .5f * sin(t)
            translate(center.x, center.y) {
                scale(unit, Offset.Zero) {
                    when (world) {
                        World.Garden -> {
                            drawLine(ink, Offset(0f, 8f), Offset(0f, -4f - 2f * pulse), 1.5f, StrokeCap.Round)
                            translate(0f, 4f - 2f * pulse) {
                                rotate(pulse * 18f, Offset.Zero) { drawPath(leaf, ink) }
                            }
                            translate(0f, -1f - 2f * pulse) {
                                scale(-.87f, .87f, Offset.Zero) {
                                    rotate((1 - pulse) * 18f, Offset.Zero) { drawPath(leaf, ink, .81f) }
                                }
                            }
                        }
                        World.Orbit -> {
                            val brass = colors.secondary
                            drawCircle(brass, 8f, Offset.Zero, .79f, Stroke(1f))
                            drawCircle(brass, 2.5f, Offset.Zero)
                            val p = Offset(cos(t), sin(t)) * 8f
                            drawCircle(brass, 4f, p, .23f)
                            drawCircle(brass, 2.3f, p)
                            drawCircle(brass, 1.4f, -p)
                        }
                        World.Port -> repeat(3) { i ->
                            val hop = ((phase * 12).toInt() + 12 - i * 3) % 12
                            val y = when (hop) { 1 -> -6f; 0, 2 -> -3f; else -> 0f }
                            val p = Offset(i * 8f - 11f, y)
                            drawRect(colors.outline, p + Offset(0f, 2f), Size(6f, 6f))
                            drawRect(if (hop < 3) ink else colors.onSurfaceVariant, p, Size(6f, 6f))
                            drawRect(colors.surface, p + Offset(1f, 1f), Size(2f, 1f))
                        }
                        World.Form -> {
                            val offset = Offset(6f * cos(t), 4f * sin(t))
                            drawCircle(if (dark) colors.onSurface else colors.secondary, 5f, -offset)
                            rotate(90f * pulse, offset) {
                                drawRect(ink, offset - Offset(4.5f, 4.5f), Size(9f, 9f))
                            }
                        }
                        World.Tide -> {
                            drawRoundRect(ink, Offset(-17f, -3f), Size(34f, 6f), CornerRadius(3f))
                            translate(10f * sin(t), 0f) {
                                drawRoundRect(lens, Offset(-6f, -2f), Size(12f, 4f), CornerRadius(2f))
                            }
                        }
                    }
                }
            }
        }
    })
}

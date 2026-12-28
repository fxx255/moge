package com.moge.app.ui.solve

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.moge.app.ui.components.FibreOpacity
import com.moge.app.ui.components.LocalPaperPageMotion
import com.moge.app.ui.components.paperFibre
import com.moge.app.ui.components.pixelFace
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun Modifier.worldScratchPad(world: World): Modifier {
    val c = MaterialTheme.colorScheme
    val solid = MogeTheme.enhancedContrast
    val edge = if (solid) c.onSurface else c.secondary
    val shape = world.shapes.medium
    return when (world) {
        World.Garden -> {
            val fibre = paperFibre(world)
            val note = background(c.surface, shape)
            val surface = if (fibre != null) note.background(fibre, shape, FibreOpacity) else note
            surface.border(1.dp, edge.copy(alpha = if (solid) 1f else .48f), shape).drawBehind {
                val u = 1.dp.toPx()
                drawLine(edge, Offset(u, 17 * u), Offset(u, size.height - 17 * u), 3 * u, StrokeCap.Round)
            }
        }
        World.Orbit -> background(c.surface, shape).border(1.dp, edge, shape).drawBehind {
            val u = 1.dp.toPx()
            for (i in -3..3) {
                val x = center.x + i * u * 7f
                drawLine(edge, Offset(x, 0f), Offset(x, (if (i == 0) 6f else 3f) * u), u)
            }
            drawCircle(c.surface, 4f * u, Offset(center.x, size.height))
            rotate(45f, Offset(center.x, size.height)) {
                drawRect(edge, Offset(center.x - 2 * u, size.height - 2 * u), Size(4 * u, 4 * u))
            }
        }
        World.Port -> pixelFace(radius = 7.dp, depth = 3.dp)
            .border(2.dp, c.outline, RoundedCornerShape(7.dp)).drawBehind {
                val u = 1.dp.toPx()
                drawRoundRect(c.outline, Offset(4 * u, 4 * u), Size(size.width - 8 * u, size.height - 8 * u),
                    CornerRadius(3 * u), style = Stroke(u))
            }
        World.Form -> background(c.surface, shape).border(2.dp, c.onSurface, shape).drawBehind {
            val u = 1.dp.toPx()
            drawRect(c.onSurface, Offset(0f, 2 * u), Size(5 * u, size.height - 4 * u))
            drawRect(c.primary, Offset(size.width - 42 * u, 0f), Size(26 * u, 5 * u))
            drawRect(c.secondary, Offset(size.width - 14 * u, 0f), Size(12 * u, 5 * u))
        }
        World.Tide -> if (solid) background(c.surface, shape).border(1.dp, edge, shape)
            else background(Brush.linearGradient(listOf(c.surface.copy(.97f), c.surfaceVariant.copy(.69f), c.surface)), shape)
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.89f), c.primary.copy(.35f),
                    Color.White.copy(.68f), c.primary.copy(.48f))), shape)
    }
}

@Composable
internal fun WorldGeneratingIndicator(world: World) {
    val active = LocalPaperPageMotion.current.active && !MogeTheme.enhancedContrast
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
            val t = (clock?.floatValue ?: 0f) * FullTurn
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
                            val hop = ((t / FullTurn * 12).toInt() + 12 - i * 3) % 12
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

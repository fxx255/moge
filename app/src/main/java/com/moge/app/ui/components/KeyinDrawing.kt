package com.moge.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.moge.app.ui.theme.KeyinColors
import com.moge.app.ui.theme.KeyinStyle
import com.moge.app.ui.theme.MogeTheme
import kotlin.random.Random

@Composable
internal fun Modifier.keyinTitlePlaque(): Modifier {
    val colors = MogeTheme.keyin ?: return this
    return drawWithCache {
        val radius = KeyinStyle.titleRadius.toPx()
        val edge = KeyinStyle.outline.toPx()
        val stamp = KeyinStyle.reliefInset.toPx()
        val grainInset = stamp * 2f
        // Relief is drawn inside the measured plaque. Reserve a positive area for the grain.
        if (colors.enhanced || size.minDimension <= 2f * grainInset) {
            val stroke = if (colors.enhanced) KeyinStyle.enhancedOutline.toPx() else edge
            return@drawWithCache onDrawBehind {
                drawRoundRect(colors.plaque, cornerRadius = CornerRadius(radius))
                inset(stroke / 2) {
                    drawRoundRect(colors.edge, cornerRadius = CornerRadius(radius - stroke / 2),
                        style = Stroke(stroke))
                }
            }
        }
        val rim = Brush.linearGradient(listOf(colors.rimLight, colors.plaque, colors.rimDark),
            end = Offset(size.width, size.height))
        val wall = Brush.verticalGradient(
            0f to colors.wellShade, 0.46f to colors.faceShade, 1f to colors.wellLight,
            startY = stamp, endY = size.height - stamp,
        )
        val face = Brush.linearGradient(listOf(colors.faceLight, colors.plaque, colors.faceShade),
            start = Offset(stamp, stamp), end = Offset(size.width - stamp, size.height - stamp))
        // A small cached stipple stays inside the plate and has no bitmap or per-frame work.
        val random = Random(41)
        val grain = List((size.width / density * 2).toInt().coerceIn(32, 420)) {
            Offset(grainInset + random.nextFloat() * (size.width - 2f * grainInset),
                grainInset + random.nextFloat() * (size.height - 2f * grainInset))
        }
        val grainInk = colors.wellLight.copy(alpha = 0.16f)
        onDrawBehind {
            drawRoundRect(colors.shadow, topLeft = Offset(0f, edge), cornerRadius = CornerRadius(radius))
            drawRoundRect(rim, cornerRadius = CornerRadius(radius))
            inset(stamp) {
                drawRoundRect(wall, cornerRadius = CornerRadius(radius - stamp))
            }
            inset(stamp + edge) {
                drawRoundRect(face, cornerRadius = CornerRadius(radius - stamp - edge))
            }
            drawPoints(grain, PointMode.Points, grainInk, strokeWidth = 0.65f * density, cap = StrokeCap.Round)
        }
    }
}

internal fun Modifier.keyinCardFinish(colors: KeyinColors, radius: Dp): Modifier {
    if (colors.enhanced) return this
    return drawWithCache {
        val stroke = KeyinStyle.outline.toPx()
        val corner = CornerRadius((radius.toPx() - stroke).coerceAtLeast(0f))
        onDrawBehind {
            // Side and bottom remain quiet. The band is inside the paper and does not
            // introduce an off-screen layer around a potentially very long answer.
            clipRect(top = stroke, bottom = minOf(size.height, 3f * stroke)) {
                inset(stroke) { drawRoundRect(colors.lip, cornerRadius = corner, style = Stroke(stroke)) }
            }
        }
    }
}

internal fun Modifier.keyinSelection(color: Color, palette: KeyinColors): Modifier = drawWithCache {
    val width = KeyinStyle.markWidth.toPx()
    val height = KeyinStyle.markHeight.toPx().coerceAtMost(size.height)
    val inset = KeyinStyle.enhancedOutline.toPx()
    val left = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - width
    val top = (size.height - height) / 2f
    val corner = CornerRadius(width / 2)
    onDrawBehind {
        drawRoundRect(color, Offset(left, top), Size(width, height), corner)
        if (!palette.enhanced) {
            drawRoundRect(palette.wellLight.copy(alpha = 0.32f), Offset(left + width * 0.22f, top),
                Size(width * 0.55f, width * 0.42f), CornerRadius(width / 3))
        }
    }
}

@Composable
internal fun Modifier.keyinHeaderOutline(): Modifier {
    val colors = MogeTheme.keyin?.takeIf { it.enhanced } ?: return this
    return border(KeyinStyle.outline, colors.edge, CircleShape)
}

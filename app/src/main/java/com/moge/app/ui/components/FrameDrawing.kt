package com.moge.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.moge.app.ui.theme.FrameColors
import com.moge.app.ui.theme.MogeTheme

private val FrameFold = 8.dp
private val FrameLineInset = 4.dp
private val FrameMinimumSpan = 16.dp
private val FrameHeaderEdge = 2.dp
private val FrameSelectedInset = 4.dp
private val FrameSelectedLength = 10.dp
private const val FrameLightOrigin = 0.06f
private const val FrameLightRadius = 0.75f

private val LocalFrameTitleMeasurement = staticCompositionLocalOf<((Int) -> Unit)?> { null }

internal fun Modifier.frameCanvas(background: Color, frame: FrameColors): Modifier = drawWithCache {
    val light = frameCanvasLight(size, frame)
    onDrawBehind {
        drawRect(background)
        light?.let { drawRect(it) }
    }
}

internal fun frameCanvasLight(size: Size, frame: FrameColors): Brush? =
    if (frame.ambientLight.alpha > 0f && size.minDimension > 0f) Brush.radialGradient(
        colors = listOf(frame.ambientLight, Color.Transparent),
        center = Offset(size.width * FrameLightOrigin, 0f),
        radius = size.maxDimension * FrameLightRadius,
    ) else null

@Composable
internal fun FrameHeaderTitleSlot(modifier: Modifier, content: @Composable () -> Unit) {
    val frame = MogeTheme.frame
    if (frame == null) {
        Box(modifier) { content() }
        return
    }
    val titleWidth = remember { mutableIntStateOf(0) }
    val recordWidth: (Int) -> Unit = remember { { titleWidth.intValue = it } }
    Box(modifier.drawBehind {
        val occupied = titleWidth.intValue
        if (occupied > 0 && size.width - occupied >= FrameMinimumSpan.toPx()) {
            val inset = FrameLineInset.toPx()
            val (from, to) = if (layoutDirection == LayoutDirection.Ltr) {
                occupied + inset to size.width - inset
            } else inset to size.width - occupied - inset
            drawLine(frame.navigationEdge, Offset(from, center.y), Offset(to, center.y), frame.stroke.toPx())
        }
    }) {
        CompositionLocalProvider(LocalFrameTitleMeasurement provides recordWidth) { content() }
    }
}

@Composable
internal fun Modifier.measureFrameTitle(): Modifier {
    val recordWidth = LocalFrameTitleMeasurement.current ?: return this
    return onSizeChanged { recordWidth(it.width) }
}

@Composable
internal fun Modifier.frameHeaderCorners(): Modifier {
    val frame = MogeTheme.frame ?: return this
    return drawBehind {
        val edge = FrameHeaderEdge.toPx()
        val arm = FrameLineInset.toPx()
        val fold = FrameFold.toPx()
        val stroke = frame.stroke.toPx()
        drawFrameCorner(frame.navigationEdge, Offset(edge, center.y), Offset(arm, fold), stroke)
        drawFrameCorner(frame.navigationEdge, Offset(size.width - edge, center.y), Offset(-arm, fold), stroke)
    }
}

internal fun Modifier.frameSelection(color: Color, frame: FrameColors): Modifier = drawBehind {
    val edge = FrameSelectedInset.toPx()
    val arm = FrameSelectedLength.toPx()
    val stroke = frame.stroke.toPx()
    drawFrameCorner(color, Offset(edge, edge), Offset(arm, arm), stroke)
    drawFrameCorner(color, Offset(size.width - edge, size.height - edge), Offset(-arm, -arm), stroke)
}

private fun DrawScope.drawFrameCorner(color: Color, start: Offset, length: Offset, stroke: Float) {
    drawLine(color, start, start + Offset(length.x, 0f), stroke)
    drawLine(color, start, start + Offset(0f, length.y), stroke)
}

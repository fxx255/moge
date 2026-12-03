package com.moge.app.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moge.app.ui.theme.EditorialColors
import kotlin.random.Random

private val EditorialGutter = 16.dp
private val EditorialStroke = 1.dp
private val TitleCut = 8.dp
private val ToolSlotInset = 6.dp
private val ToolSlotRadius = 18.dp
private val HistoryMarkerInset = 4.dp
private val HistoryMarkerWidth = 5.dp
private val HistoryMarkerLength = 24.dp
internal val EditorialDialogElevation = 12.dp

/** A small procedural texture, drawn once per canvas and repeated by the shader. */
private val paperGrain by lazy {
    val random = Random(9857)
    val edge = 128
    val pixels = IntArray(edge * edge) {
        val grain = random.nextInt(5) - random.nextInt(5)
        val tint = if (grain > 0) 0x00FFFFFF else 0
        (kotlin.math.abs(grain) shl 24) or tint
    }
    val tile = Bitmap.createBitmap(pixels, edge, edge, Bitmap.Config.ARGB_8888).asImageBitmap()
    ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
}

internal class EditorialCanvasPaint(
    private val canvas: Size,
    private val background: Color,
    private val editorial: EditorialColors,
) {
    private val light = Brush.radialGradient(listOf(editorial.ambientLight, Color.Transparent),
        center = Offset.Zero, radius = canvas.maxDimension.coerceAtLeast(1f))
    private val shade = Brush.linearGradient(listOf(Color.Transparent, editorial.ambientShade),
        start = Offset(canvas.width * 0.3f, canvas.height * 0.3f), end = Offset(canvas.width, canvas.height))

    fun draw(scope: DrawScope) = with(scope) {
        drawRect(background, size = canvas)
        if (!editorial.enhanced) {
            drawRect(light, size = canvas)
            drawRect(shade, size = canvas)
            drawRect(paperGrain, size = canvas)
        }
    }
}

internal fun Modifier.editorialCanvas(background: Color, editorial: EditorialColors): Modifier = drawWithCache {
    val paint = EditorialCanvasPaint(size, background, editorial)
    onDrawBehind { paint.draw(this) }
}

internal fun DrawScope.drawEditorialHeader(
    bounds: Size,
    background: Color,
    editorial: EditorialColors,
    backdrop: GraphicsLayer? = null,
    position: Offset = Offset.Zero,
) {
    if (backdrop == null) drawRect(background, size = bounds)
    else clipRect(right = bounds.width, bottom = bounds.height) {
        translate(-position.x, -position.y) { drawLayer(backdrop) }
    }
    val start = EditorialGutter.toPx()
    val stroke = EditorialStroke.toPx()
    val y = bounds.height - stroke / 2
    if (bounds.width > 2 * start) {
        drawLine(editorial.navigationEdge, Offset(start, y), Offset(bounds.width - start, y), stroke)
    }
}

internal fun Modifier.editorialTitleTab(editorial: EditorialColors): Modifier = drawWithCache {
    val cut = TitleCut.toPx()
    val edge = EditorialStroke.toPx()
    val right = size.width + cut
    val bottom = size.height + 4.dp.toPx()
    val top = 2.dp.toPx()
    val left = -4.dp.toPx()
    val tab = Path().apply {
        moveTo(left, bottom)
        lineTo(left, top + cut)
        lineTo(left + cut, top)
        lineTo(right - 2 * cut, top)
        lineTo(right - cut, top + cut)
        lineTo(right - cut, bottom - cut)
        lineTo(right, bottom)
    }
    onDrawBehind {
        drawPath(tab, editorial.titleTab)
        drawPath(tab, editorial.navigationEdge, style = Stroke(edge))
    }
}

internal fun Modifier.editorialToolWell(editorial: EditorialColors): Modifier = drawWithCache {
    val inset = ToolSlotInset.toPx()
    val stroke = EditorialStroke.toPx()
    val corner = CornerRadius(ToolSlotRadius.toPx())
    val topLeft = Offset(inset / 2, inset)
    val wellSize = Size((size.width - inset).coerceAtLeast(0f), (size.height - 2 * inset).coerceAtLeast(0f))
    val shade = Brush.verticalGradient(listOf(editorial.insetShade, Color.Transparent), startY = inset, endY = 2 * inset)
    onDrawBehind {
        drawRoundRect(editorial.toolWell, topLeft, wellSize, corner)
        if (!editorial.enhanced) drawRoundRect(shade, topLeft, wellSize, corner)
        drawRoundRect(editorial.navigationEdge, topLeft, wellSize, corner, style = Stroke(stroke))
        drawLine(editorial.navigationEdge, Offset(center.x, center.y - inset), Offset(center.x, center.y + inset), stroke)
    }
}

internal fun Modifier.editorialHistoryRow(editorial: EditorialColors, selected: Boolean): Modifier = drawBehind {
    val stroke = EditorialStroke.toPx()
    val y = size.height - stroke / 2
    drawLine(editorial.rule, Offset(0f, y), Offset(size.width, y), stroke)
    if (selected) {
        val left = HistoryMarkerInset.toPx()
        val width = HistoryMarkerWidth.toPx()
        val top = 12.dp.toPx()
        val bottom = top + HistoryMarkerLength.toPx()
        drawPath(Path().apply {
            moveTo(left, top)
            lineTo(left + width, top)
            lineTo(left + width, bottom - width)
            lineTo(left, bottom)
            close()
        }, editorial.accent)
    }
}

internal fun Modifier.editorialQuote(editorial: EditorialColors): Modifier = drawBehind {
    val stroke = 2 * EditorialStroke.toPx()
    drawLine(editorial.outline, Offset(stroke / 2, TitleCut.toPx()),
        Offset(stroke / 2, size.height - TitleCut.toPx()), stroke)
}

internal fun Modifier.editorialInset(editorial: EditorialColors, radius: Dp): Modifier = drawWithCache {
    val stroke = EditorialStroke.toPx()
    val clip = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(radius.toPx()))) }
    val shade = Brush.verticalGradient(listOf(editorial.insetShade, Color.Transparent), endY = ToolSlotInset.toPx())
    val borderCorner = CornerRadius((radius.toPx() - stroke / 2).coerceAtLeast(0f))
    onDrawWithContent {
        drawContent()
        if (!editorial.enhanced) clipPath(clip) { drawRect(shade, size = Size(size.width, ToolSlotInset.toPx())) }
        drawRoundRect(editorial.outline, topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke), cornerRadius = borderCorner, style = Stroke(stroke))
    }
}

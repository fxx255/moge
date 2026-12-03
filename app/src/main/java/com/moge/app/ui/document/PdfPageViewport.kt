package com.moge.app.ui.document

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

private const val PdfDoubleTapZoom = 2.5f
private const val PdfMaxZoom = 5f

@Stable
internal class PdfPageViewportState {
    private var viewport by mutableStateOf(IntSize.Zero)
    private var aspectRatio by mutableFloatStateOf(1f)
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val zoomed: Boolean get() = scale > 1f
    val pageSize: Size get() = dimensionsAt(scale)

    fun measure(size: IntSize, aspect: Float) {
        viewport = size
        aspectRatio = aspect
        offset = clamp(offset, scale)
    }

    fun transform(anchor: Offset, pan: Offset, zoom: Float) {
        if (!anchor.x.isFinite() || !anchor.y.isFinite() || !pan.x.isFinite() || !pan.y.isFinite() ||
            !zoom.isFinite() || zoom <= 0f) return
        moveTo((scale * zoom).coerceIn(1f, PdfMaxZoom), anchor, pan)
    }

    fun toggleZoom(anchor: Offset = Offset(viewport.width / 2f, viewport.height / 2f)) {
        moveTo(if (zoomed) 1f else PdfDoubleTapZoom, anchor, Offset.Zero)
    }

    private fun moveTo(target: Float, anchor: Offset, pan: Offset) {
        offset = clamp(anchor - (anchor - offset) * (target / scale) + pan, target)
        scale = target
    }

    private fun dimensionsAt(zoom: Float): Size {
        val width = viewport.width * zoom
        return Size(width, width / aspectRatio)
    }

    private fun clamp(position: Offset, zoom: Float): Offset {
        val dimensions = dimensionsAt(zoom)
        return Offset(position.x.coerceIn((viewport.width - dimensions.width).coerceAtMost(0f), 0f),
            position.y.coerceIn((viewport.height - dimensions.height).coerceAtMost(0f), 0f))
    }
}

@Composable
internal fun PdfPageViewport(
    bitmap: Bitmap,
    state: PdfPageViewportState,
    description: String,
    modifier: Modifier,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val aspect = bitmap.width.toFloat() / bitmap.height
    Canvas(modifier.clipToBounds().testTag("pdf-page-viewport")
        .semantics { contentDescription = description }
        .onSizeChanged { state.measure(it, aspect) }
        .pointerInput(state) {
            detectTransformGestures { centroid, pan, zoom, _ -> state.transform(centroid, pan, zoom) }
        }
        .pointerInput(state) {
            detectTapGestures(onDoubleTap = state::toggleZoom)
        }) {
        val pageSize = state.pageSize
        if (pageSize.width >= 1f && pageSize.height >= 1f) {
            drawImage(image, dstOffset = IntOffset(state.offset.x.roundToInt(), state.offset.y.roundToInt()),
                dstSize = IntSize(pageSize.width.roundToInt(), pageSize.height.roundToInt()),
                filterQuality = FilterQuality.Medium)
        }
    }
}

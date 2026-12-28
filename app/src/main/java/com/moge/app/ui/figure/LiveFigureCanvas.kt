package com.moge.app.ui.figure

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moge.app.data.figure.FigurePathResolver
import com.moge.app.data.parse.LiveFigureDraft
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.data.parse.previewModel
import com.moge.app.domain.plot.plotWidth
import com.moge.app.ui.components.excludePageSwipe
import com.moge.app.ui.theme.MogeTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

internal val FigureMinimumWidth = 520.dp

private data class SceneStyle(val width: Int, val density: Float, val dark: Boolean) {
    fun prepare(model: ReplyFigure?): FigureScene? = when (model) {
        is ReplyFigure.Plot -> plotScene(model.spec, width, density,
            if (dark) PlotBitmapRenderer.Theme.DARK else PlotBitmapRenderer.Theme.LIGHT)
        is ReplyFigure.Diagram -> DiagramRenderer.scene(model.spec, dark)
        else -> null
    }
}

@Composable
private fun style(): SceneStyle {
    val metrics = LocalContext.current.resources.displayMetrics
    return SceneStyle(plotWidth(minOf(metrics.widthPixels, metrics.heightPixels)), metrics.density, MogeTheme.paper.isChalk)
}

/** Failure to preview a partial spec is normal. Keep the last drawable snapshot;
 * do not turn invalid model output into a Compose exception or a model retry. */
private suspend fun <T> prepare(block: () -> T?): T? = try {
    withContext(Dispatchers.Default) { block() }
} catch (cancelled: CancellationException) { throw cancelled }
catch (_: Exception) { null }
catch (_: OutOfMemoryError) { null }

@Composable
internal fun rememberLiveFigure(draft: LiveFigureDraft?, hasPng: Boolean): FigurePlayback? {
    val style = style()
    val animate = MogeTheme.motionEnabled && !MogeTheme.enhancedContrast
    var ink by remember(style, animate) { mutableStateOf<FigurePlayback?>(null) }
    val latest by rememberUpdatedState(draft)
    LaunchedEffect(style, animate, hasPng, draft?.figureId, draft?.type) {
        if (draft == null) {
            if (!hasPng) ink = null
            return@LaunchedEffect
        }
        // Layout can exceed the SSE cadence on slow devices. Let the current job
        // finish, then take only the newest snapshot instead of starving the canvas.
        var previous: ReplyFigure? = null
        snapshotFlow { latest }.conflate().collect { update ->
            val model = prepare { update?.previewModel() } ?: return@collect
            if (previous == model) return@collect
            val scene = prepare { style.prepare(model) } ?: return@collect
            ink = FigurePlayback(scene, ink, animate)
            previous = model
        }
    }
    LaunchedEffect(ink) { ink?.play() }
    return ink
}

@Composable
internal fun rememberReplayLoader(): suspend (FigurePathResolver, String) -> FigurePlayback? {
    val style = style()
    return remember(style) {
        { resolver: FigurePathResolver, path: String ->
            prepare { style.prepare(resolver.readSpec(path)) }?.let { FigurePlayback(it, null, true) }
        }
    }
}

@Composable
internal fun LiveFigureCanvas(ink: FigurePlayback, label: String, onClick: (() -> Unit)? = null) {
    val scene = ink.scene
    val fallback = remember { if (Build.VERSION.SDK_INT < 28) LegacyInkBuffer() else null }
    val shape = MaterialTheme.shapes.small
    val paper = MogeTheme.paper
    BoxWithConstraints(Modifier.fillMaxWidth().clip(shape)
        .border(BorderStroke(1.dp, paper.cardStroke.copy(alpha = .25f)), shape)) {
        val scroller = if (scene.wide) Modifier.excludePageSwipe().horizontalScroll(rememberScrollState()) else Modifier
        val viewport = if (scene.wide) maxOf(maxWidth, FigureMinimumWidth) else maxWidth
        Box(Modifier.fillMaxWidth().then(scroller)) {
            Canvas(Modifier.width(viewport).aspectRatio(scene.width / scene.height)
                .testTag("live-figure").semantics { contentDescription = label }
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
                val canvas = drawContext.canvas.nativeCanvas
                if (fallback != null && canvas.isHardwareAccelerated) {
                    fallback.draw(canvas, size.width, size.height, ink)
                } else ink.draw(canvas, size.width, size.height)
            }
        }
    }
}

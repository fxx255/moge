package com.moge.app.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.PaperHeaderColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal class PaperControl(val layer: GraphicsLayer, val zIndex: Float,
    val headerInk: Boolean, val alpha: () -> Float, val offsetX: () -> Float) {
    var position by mutableStateOf(Offset.Zero)
}

internal class NavigationPaperHeader(val active: () -> Boolean, val preview: () -> Boolean,
    val targetTilt: Float, val underlay: Boolean, val zIndex: Float, val flatFace: () -> Boolean) {
    var position by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(Size.Zero)
}

internal class PaperStripPose {
    private var initialized = false
    val tilt = Animatable(-2f)
    val underlayAlpha = Animatable(1f)
    val progress: Float get() = ((tilt.value + 2f) / 4f).coerceIn(0f, 1f)

    suspend fun show(target: Float, underlay: Boolean, motion: Boolean) = coroutineScope {
        val snap = !initialized || !motion
        initialized = true
        launch { if (snap) tilt.snapTo(target) else tilt.animateTo(target, tween(520, easing = FastOutSlowInEasing)) }
        launch {
            val alpha = if (underlay) 1f else 0f
            if (snap) underlayAlpha.snapTo(alpha) else underlayAlpha.animateTo(alpha, tween(180))
        }
    }
}

internal class PaperNavigationScope {
    val controls = mutableStateMapOf<PaperControl, Unit>()
    val headers = mutableStateMapOf<NavigationPaperHeader, Unit>()
    val orderedControls by derivedStateOf { controls.keys.sortedBy { it.zIndex } }
    val measuredHeader by derivedStateOf {
        val active = headers.keys.lastOrNull { it.active() }
        active?.takeIf { it.size != Size.Zero }
            ?: if (active != null) headers.keys.lastOrNull { it.size != Size.Zero } else null
    }
    private val previewHeader by derivedStateOf { headers.keys.lastOrNull { it.preview() } }
    var origin by mutableStateOf(Offset.Zero)
    val pose = PaperStripPose()
    var dragFraction: (() -> Float)? by mutableStateOf(null)
    private var dragStart by mutableStateOf(-2f to 1f)
    private val currentPose by derivedStateOf(structuralEqualityPolicy()) {
        val fraction = dragFraction?.invoke() ?: return@derivedStateOf pose.tilt.value to pose.underlayAlpha.value
        val target = previewHeader ?: return@derivedStateOf dragStart
        val (startTilt, startAlpha) = dragStart
        val targetAlpha = if (target.underlay) 1f else 0f
        (startTilt + (target.targetTilt - startTilt) * fraction) to
            (startAlpha + (targetAlpha - startAlpha) * fraction)
    }
    var composerHeight by mutableStateOf(0)
    var composerInputTop by mutableStateOf<Float?>(null)

    fun beginDrag() {
        dragStart = pose.tilt.value to pose.underlayAlpha.value
    }

    fun effectivePose(): Pair<Float, Float> = currentPose

    suspend fun finishDrag(commit: Boolean) {
        val header = headers.keys.lastOrNull { if (commit) it.preview() else it.active() }
        pose.tilt.snapTo(header?.targetTilt ?: dragStart.first)
        pose.underlayAlpha.snapTo(if (header?.underlay != false) 1f else 0f)
    }
}

internal val LocalPaperNavigationScope = staticCompositionLocalOf<PaperNavigationScope?> { null }

@Composable
internal fun navigationPaperHeader(targetTilt: Float, showUnderlay: Boolean, zIndex: Float,
    headerActive: Boolean, flatFace: Boolean): NavigationPaperHeader? {
    val scope = LocalPaperNavigationScope.current ?: return null
    val active = rememberUpdatedState(headerActive)
    val flat = rememberUpdatedState(flatFace)
    val preview = rememberUpdatedState(LocalPaperPageMotion.current.swipeTarget)
    val header = remember(scope, zIndex, targetTilt, showUnderlay) {
        NavigationPaperHeader({ active.value }, { preview.value }, targetTilt, showUnderlay, zIndex) { flat.value }
    }
    DisposableEffect(scope, header) {
        scope.headers[header] = Unit
        onDispose { scope.headers.remove(header) }
    }
    val motion = MogeTheme.motionEnabled
    LaunchedEffect(scope, active.value, targetTilt, showUnderlay, motion) {
        if (active.value) scope.pose.show(targetTilt, showUnderlay, motion)
    }
    return header
}

/** Keep one sheet behind navigation and draw fixed controls above both moving pages. */
@Composable
internal fun PaperNavigationLayers(content: @Composable () -> Unit) {
    val scope = remember { PaperNavigationScope() }
    val paper = MogeTheme.paper
    val editorial = MogeTheme.editorial
    val frame = MogeTheme.frame
    val keyin = MogeTheme.keyin
    val background = MaterialTheme.colorScheme.background
    val line = PaperHeaderColors.outline
    val shadow = PaperHeaderColors.shadow
    Box(Modifier.fillMaxSize()
        .onGloballyPositioned { scope.origin = it.positionInRoot() }
        .drawWithCache {
            val canvas = editorial?.let { EditorialCanvasPaint(size, background, it) }
            val frameLight = frame?.let { frameCanvasLight(size, it) }
            // Paper stays fixed during a swipe. Record its paint once and reuse it for the header mask.
            val backdrop = if (keyin != null) null else obtainGraphicsLayer().apply {
                record {
                    if (canvas != null) canvas.draw(this) else {
                        drawRect(background)
                        if (frame == null) drawPaperGrid(paper.grid) else frameLight?.let { drawRect(it) }
                    }
                }
            }
            onDrawWithContent {
                if (backdrop == null) drawRect(background) else drawLayer(backdrop)
                // Keep a measured source until the destination has been placed. Paper is
                // drawn once, independently of either page's ink or enter/exit animation.
                val header = scope.measuredHeader
                val (tilt, underlayAlpha) = scope.effectivePose()
                val progress = ((tilt + 2f) / 4f).coerceIn(0f, 1f)
                if (header != null && !header.flatFace() && editorial == null && frame == null && keyin == null) {
                    val offset = header.position - scope.origin
                    translate(offset.x, offset.y) {
                        drawPaperUnderlay(header.size, tilt, paper.headerUnderlay, line, underlayAlpha)
                    }
                }
                drawContent()
                fun front() {
                    if (header == null) return
                    val offset = header.position - scope.origin
                    val position = Offset(offset.x, offset.y - paperHeaderLift(progress))
                    translate(position.x, position.y) {
                        when {
                            frame != null || keyin != null || header.flatFace() -> drawRect(background, size = header.size)
                            editorial != null -> drawEditorialHeader(header.size, background, editorial, requireNotNull(backdrop), position)
                            else -> drawPaperFront(header.size, progress, paper.headerPaper, line, shadow)
                        }
                    }
                }
                var frontDrawn = false
                scope.orderedControls.forEach { control ->
                    if (control.headerInk && header == null) return@forEach
                    if (!frontDrawn && control.zIndex >= (header?.zIndex ?: 1f)) {
                        front(); frontDrawn = true
                    }
                    val alpha = control.alpha().coerceIn(0f, 1f)
                    if (alpha > 0f) {
                        val offset = control.position - scope.origin
                        control.layer.alpha = alpha
                        translate(offset.x + control.offsetX(), offset.y) { drawLayer(control.layer) }
                    }
                }
                if (!frontDrawn) front()
            }
        }) {
        CompositionLocalProvider(LocalPaperNavigationScope provides scope) { content() }
    }
}

@Composable
internal fun hasNavigationPaper(): Boolean = LocalPaperNavigationScope.current != null

/** Draw above NavHost entries without changing layout, input ownership or lazy-list measurement. */
@Composable
internal fun Modifier.aboveMovingPages(enabled: Boolean, zIndex: Float, headerInk: Boolean = false,
    offsetX: () -> Float = { 0f }, alpha: () -> Float = { 1f }): Modifier {
    val scope = LocalPaperNavigationScope.current ?: return this
    val layer = rememberGraphicsLayer()
    val currentAlpha = rememberUpdatedState(alpha)
    val currentOffset = rememberUpdatedState(offsetX)
    val control = remember(layer, zIndex, headerInk) {
        PaperControl(layer, zIndex, headerInk, { currentAlpha.value() }, { currentOffset.value() })
    }
    DisposableEffect(scope, control, enabled) {
        if (enabled) scope.controls[control] = Unit
        onDispose { scope.controls.remove(control) }
    }
    return onGloballyPositioned { control.position = it.positionInRoot() }.drawWithContent {
        if (enabled) layer.record { this@drawWithContent.drawContent() }
        else drawContent()
    }
}

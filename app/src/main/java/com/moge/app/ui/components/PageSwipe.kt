package com.moge.app.ui.components

import com.moge.app.R
import com.moge.app.ui.localization.appString

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private class SwipeExclusions {
    val regions = mutableMapOf<Any, LayoutCoordinates>()
    fun contains(point: Offset) = regions.values.any {
        it.isAttached && it.boundsInRoot().contains(point)
    }
}
private val LocalSwipeExclusions = staticCompositionLocalOf<SwipeExclusions?> { null }

/** Child scrollbars and the composer keep their own gestures, including native text selection. */
internal fun Modifier.excludePageSwipe(): Modifier = composed {
    val exclusions = LocalSwipeExclusions.current
    if (exclusions == null) this else {
        val key = remember { Any() }
        DisposableEffect(exclusions, key) { onDispose { exclusions.regions.remove(key) } }
        this.onGloballyPositioned { exclusions.regions[key] = it }
    }
}

/** Lock horizontally without stealing scrolling, selection, or excluded child gestures. */
@Composable
internal fun PageSwipeSurface(
    enabled: Boolean = true,
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    leftLabel: String = appString(R.string.ui_swipe_left_to_switch_page_a0ad1),
    rightLabel: String = appString(R.string.ui_swipe_right_to_switch_page_ffbaf),
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val exclusions = remember { SwipeExclusions() }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val left by rememberUpdatedState(onLeft)
    val right by rememberUpdatedState(onRight)
    val active by rememberUpdatedState(enabled)
    val interactive = LocalInteractivePageSwipe.current
    val config = LocalViewConfiguration.current
    val input = remember {
        PageSwipeInput(
            acceptsDown = { active && !exclusions.contains(it) },
            acceptsDirection = { active && if (it < 0) left != null else right != null },
        )
    }
    DisposableEffect(interactive, input) {
        interactive?.input = input
        onDispose { if (interactive?.input === input) interactive.input = null }
    }
    Box(modifier.fillMaxSize().onGloballyPositioned { rootOrigin = it.localToRoot(Offset.Zero) }
        .semantics {
            customActions = if (!enabled) emptyList() else buildList {
                if (onLeft != null) add(CustomAccessibilityAction(leftLabel) { left?.invoke(); true })
                if (onRight != null) add(CustomAccessibilityAction(rightLabel) { right?.invoke(); true })
            }
        }
        .pointerInput(interactive, input, config) {
            val threshold = 72.dp.toPx()
            awaitEachGesture {
                // Native selectable TextViews can consume DOWN; inspect before their handling.
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!input.acceptsDown(rootOrigin + down.position)) return@awaitEachGesture
                trackPageSwipe(down, config, enabled = { active }) { direction ->
                    when {
                        !input.acceptsDirection(direction) -> null
                        interactive != null -> interactive.takeIf { it.start(direction, size.width.toFloat()) }
                        else -> object : PageSwipeDrag {
                            override fun drag(displacement: Float) = Unit

                            override fun release(displacement: Float, velocity: Float, cancelled: Boolean) {
                                if (!cancelled && abs(displacement) >= threshold) {
                                    if (displacement < 0) left?.invoke() else right?.invoke()
                                }
                            }
                        }
                    }
                }
            }
        }) {
        CompositionLocalProvider(LocalSwipeExclusions provides exclusions, content = content)
    }
}

/** The same lock, velocity and cancellation rules apply to an uninterrupted or retained touch. */
internal suspend fun AwaitPointerEventScope.trackPageSwipe(
    down: PointerInputChange,
    config: ViewConfiguration,
    enabled: () -> Boolean = { true },
    start: (direction: Int) -> PageSwipeDrag?,
) {
    var drag: PageSwipeDrag? = null
    val velocity = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
    try {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (!enabled() || event.changes.size != 1) break
            val change = event.changes.single()
            // Android ACTION_CANCEL arrives as an already-consumed UP.
            if (change.id != down.id || (!change.pressed && change.isConsumed)) break
            velocity.addPosition(change.uptimeMillis, change.position)
            val delta = change.position - down.position
            val horizontal = abs(delta.x) > abs(delta.y) * 1.5f
            if (drag == null) {
                if (change.uptimeMillis - down.uptimeMillis >= config.longPressTimeoutMillis) break
                if (abs(delta.y) > config.touchSlop && abs(delta.y) >= abs(delta.x)) break
                if (horizontal && abs(delta.x) > config.touchSlop * 2) {
                    drag = start(if (delta.x > 0) 1 else -1) ?: break
                }
            }
            drag?.let {
                change.consume()
                it.drag(delta.x)
                if (!change.pressed) {
                    drag = null
                    it.release(delta.x, velocity.calculateVelocity().x, cancelled = !horizontal)
                }
            }
            if (!change.pressed) break
        }
    } finally {
        drag?.release(0f, 0f, cancelled = true)
    }
}

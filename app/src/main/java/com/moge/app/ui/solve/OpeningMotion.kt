package com.moge.app.ui.solve

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World
import kotlinx.coroutines.delay
import kotlin.math.PI

internal const val FullTurn = (2 * PI).toFloat()

@Composable
internal fun rememberOpeningPhase(world: World, active: Boolean): FloatState? =
    // 360 s is a whole number of revolutions for both the 120 s and 90 s dials.
    rememberWorldPhase(world, active, if (world == World.Orbit) 360_000L else 12_000L)

/** Observe only in draw / graphicsLayer, not in composition. A parked page keeps its last pose. */
@Composable
internal fun rememberWorldPhase(world: World, active: Boolean, periodMs: Long): FloatState? {
    if (!MogeTheme.motionEnabled) return null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val phase = remember(world, periodMs) { mutableFloatStateOf(0f) }
    if (active) {
        LaunchedEffect(lifecycle, world, periodMs) {
            val period = periodMs * 1_000_000L
            var elapsed = (phase.floatValue * period).toLong()
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // The infinite-animation variant of withFrameNanos also honours the host's
                // InfiniteAnimationPolicy. Do not count time spent outside RESUMED.
                val pixel = world == World.Port
                var previous = if (pixel) 0L else withInfiniteAnimationFrameNanos { it }
                while (true) {
                    val now = if (pixel) {
                        delay(100)
                        previous + 100_000_000L
                    } else withInfiniteAnimationFrameNanos { it }
                    elapsed = (elapsed + (now - previous).coerceAtLeast(0L)) % period
                    previous = now
                    phase.floatValue = elapsed.toFloat() / period
                }
            }
        }
    }
    return phase
}

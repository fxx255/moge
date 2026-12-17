package com.moge.app.ui.solve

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

/** A single clock per opening. Read its value only during drawing or layer transforms. */
@Composable
internal fun rememberOpeningPhase(world: World, active: Boolean): FloatState? {
    if (!MogeTheme.motionEnabled) return null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val phase = remember(world) { mutableFloatStateOf(0f) }
    if (active) {
        LaunchedEffect(lifecycle, world) {
            val step = if (world == World.Port) 100L else 40L
            val period = if (world == World.Orbit) 36_000L else 12_000L
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(step)
                    phase.floatValue = (phase.floatValue + step.toFloat() / period) % 1f
                }
            }
        }
    }
    return phase
}

internal const val FullTurn = (2 * PI).toFloat()

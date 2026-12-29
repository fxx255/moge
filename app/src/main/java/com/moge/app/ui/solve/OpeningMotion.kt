package com.moge.app.ui.solve

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import com.moge.app.ui.components.rememberWorldPhase
import com.moge.app.ui.theme.World
import kotlin.math.PI

internal const val FullTurn = (2 * PI).toFloat()

@Composable
internal fun rememberOpeningPhase(world: World, active: Boolean): FloatState? =
    // 360 s is a whole number of revolutions for both the 120 s and 90 s dials.
    rememberWorldPhase(world, active, if (world == World.Orbit) 360_000L else 12_000L)

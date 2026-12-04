package com.moge.app.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset

internal interface PageSwipeDrag {
    fun drag(displacement: Float)
    fun release(displacement: Float, velocity: Float, cancelled: Boolean)
}

internal class PageSwipeInput(
    val acceptsDown: (Offset) -> Boolean,
    val acceptsDirection: (Int) -> Boolean,
)

/** Direct manipulation is separate from the screen's accessible navigation actions. */
internal interface InteractivePageSwipe : PageSwipeDrag {
    var input: PageSwipeInput?
    fun start(direction: Int, width: Float): Boolean
}

internal val LocalInteractivePageSwipe = staticCompositionLocalOf<InteractivePageSwipe?> { null }

/** A deliberate reverse fling cancels even after crossing the distance threshold. */
internal fun completePageSwipe(progress: Float, velocity: Float, minimumVelocity: Float): Boolean = when {
    velocity <= -minimumVelocity -> false
    progress >= 0.32f -> true
    else -> progress > 0.04f && velocity >= minimumVelocity
}

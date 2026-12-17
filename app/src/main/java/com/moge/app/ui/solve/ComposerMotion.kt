package com.moge.app.ui.solve

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.moge.app.ui.components.PaperControlHorizontalTravel
import com.moge.app.ui.components.PaperControlVerticalTravel
import com.moge.app.ui.components.paperControlSwipeFraction
import com.moge.app.ui.theme.ConversationComposerStyle
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World
import kotlin.math.sin

@Composable
internal fun Modifier.composerMotion(
    switchingPage: Boolean,
    swipeDirection: Int,
    swipeProgress: (() -> Float)?,
    scrollSway: () -> Float,
): Modifier {
    val world = MogeTheme.world
    val motion = MogeTheme.motionEnabled
    val shadow = when {
        MogeTheme.enhancedContrast -> 0f
        world == null -> 1f
        world == World.Garden -> .85f
        else -> 0f
    }
    val style = ConversationComposerStyle
    val direction = swipeDirection.coerceIn(-1, 1)
    val automatic = switchingPage && swipeProgress == null && motion
    val elevation by animateDpAsState(
        if (automatic) style.pageSwitchElevation else style.restingElevation,
        tween(if (motion) style.shadowAnimationMillis else 0), label = "composer-page-shadow",
    )
    val drift by animateDpAsState(
        if (automatic) PaperControlHorizontalTravel * direction else 0.dp,
        if (world != null && motion) spring(dampingRatio = .5f, stiffness = 440f)
        else tween(if (motion) 160 else 0), label = "composer-page-drift",
    )
    return graphicsLayer {
        val progress = if (motion) swipeProgress?.invoke()?.coerceIn(0f, 1f) else null
        val depth = progress?.let(::paperControlSwipeFraction)
        // The return stroke follows the finger too. Reversing or handing off the page
        // leaves no spring running on the previous draft. Peak travel stays under 7dp.
        translationX = when {
            !motion -> 0f
            depth == null -> drift.toPx()
            else -> {
                val rebound = if (world == null) 0f else 1.35f * sin(2 * Math.PI * progress).toFloat()
                PaperControlHorizontalTravel.toPx() * direction * (depth + rebound)
            }
        }
        translationY = if (motion) PaperControlVerticalTravel.toPx() * scrollSway() else 0f
        shadowElevation = shadow * if (depth == null) elevation.toPx()
            else style.restingElevation.toPx() + style.swipeElevationDelta.toPx() * depth
        shape = RoundedCornerShape(style.cornerRadius)
    }
}

package com.moge.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal object PaperHeaderColors {
    val outline: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)

    val shadow: Color
        @Composable @ReadOnlyComposable
        get() = Color.Black.copy(alpha = if (MogeTheme.paper.isChalk) 0.18f else 0.1f)
}

internal object PaperTextColors {
    val answerLabel: Color
        @Composable @ReadOnlyComposable
        get() = with(MaterialTheme.colorScheme) {
            when {
                MogeTheme.frame != null || MogeTheme.keyin != null -> onSurfaceVariant
                MogeTheme.editorial != null -> onSurface
                else -> primary
            }
        }

    val metadata: Color
        @Composable @ReadOnlyComposable
        get() = with(MaterialTheme.colorScheme) {
            if (MogeTheme.editorial != null || MogeTheme.frame != null || MogeTheme.keyin != null) onSurfaceVariant else primary
        }
}

internal object ConversationComposerStyle {
    val cornerRadius = 32.dp
    val restingElevation = 8.dp
    val pageSwitchElevation = 14.dp
    val swipeElevationDelta = pageSwitchElevation - restingElevation
    const val shadowAnimationMillis = 160
    const val editorialShadowStrength = 0.32f
}

internal object PaperSearchStyle {
    val panelCornerRadius = 17.dp
    val panelBorderWidth = 1.dp
    val panelElevation = 8.dp
    val fieldCornerRadius = 11.dp
    val filterCornerRadius = 8.dp
}

package com.moge.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import com.moge.app.data.prefs.ListMarkerSettings

internal val LocalListMarkerSettings = staticCompositionLocalOf { ListMarkerSettings() }

internal fun listMarkerAccent(chalk: Boolean): Int = if (chalk) 0xFF9DB9AE.toInt() else 0xFF71867E.toInt()

@Composable
internal fun markdownMarkerAccent(): Int =
    if (MogeTheme.editorial != null || MogeTheme.frame != null || MogeTheme.keyin != null || MogeTheme.enhancedContrast)
        MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    else listMarkerAccent(MogeTheme.paper.isChalk)

@Composable
internal fun markdownSelectionAlpha(): Int = when {
    MogeTheme.enhancedContrast -> 18
    MogeTheme.editorial != null || MogeTheme.frame != null || MogeTheme.keyin != null -> 31
    else -> 64
}

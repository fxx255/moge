package com.moge.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.moge.app.data.prefs.ThemeStyle

internal val ThemeStyle.recordingThemeDark: Boolean?
    get() = when (this) {
        ThemeStyle.VERMILION -> false
        ThemeStyle.INDIGO -> true
        else -> null
    }

internal fun recordingPalette(style: ThemeStyle, enhanced: Boolean): AppearancePalette {
    val dark = style == ThemeStyle.INDIGO
    val base = appearancePalette(ThemeStyle.PLAIN_PAPER, dark, enhanced).colors
    val ink = Color(if (dark) 0xFFF5F1FF else 0xFF191A20)
    val muted = if (enhanced) ink else Color(if (dark) 0xFFBFC2DB else 0xFF4E5564)
    val border = Color(if (dark) 0xFF898CA9 else 0xFF787268)
    val accent = Color(when {
        dark -> 0xFFD0F75E
        enhanced -> 0xFF791B10
        else -> 0xFFA82F20
    })
    val onAccent = Color(if (dark) 0xFF1A2300 else 0xFFFFFFFF)
    val canvas = Color(if (dark) 0xFF101122 else 0xFFF3F0E9)
    val surface = Color(if (dark) 0xFF1B1C30 else 0xFFFFFFFF)
    val raised = Color(if (dark) 0xFF2A2944 else 0xFFECE6DA)
    val colors = base.copy(
        primary = accent, onPrimary = onAccent, inversePrimary = Color(if (dark) 0xFF3E5500 else 0xFFFFBBAD),
        primaryContainer = raised, onPrimaryContainer = ink,
        secondary = muted, onSecondary = surface, secondaryContainer = raised, onSecondaryContainer = ink,
        tertiary = accent, onTertiary = onAccent, tertiaryContainer = raised, onTertiaryContainer = ink,
        background = canvas, onBackground = ink, surface = surface, onSurface = ink,
        surfaceVariant = raised, onSurfaceVariant = muted, surfaceTint = accent,
        surfaceBright = surface, surfaceDim = canvas, surfaceContainerLowest = surface,
        surfaceContainerLow = canvas, surfaceContainer = raised, surfaceContainerHigh = raised,
        surfaceContainerHighest = raised, outline = border,
        outlineVariant = if (enhanced) ink else border.copy(alpha = 0.56f),
    )
    return AppearancePalette(colors, untexturedPaper(colors, dark))
}

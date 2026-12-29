package com.moge.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.imaging.FigurePaper

@Immutable
internal data class AppearancePalette(
    val colors: ColorScheme,
    val paper: PaperColors,
    val world: World? = null,
) {
    fun figurePaper(enhanced: Boolean): FigurePaper =
        if (world == null && !enhanced) FigurePaper.classic(paper.isChalk)
        else FigurePaper(paper.isChalk, colors.surface.toArgb(), colors.onSurface.toArgb(),
            colors.onSurfaceVariant.toArgb(), enhanced)
}

private val DefaultLight = AppearancePalette(PaperColorScheme, PaperExtras)
private val DefaultDark = AppearancePalette(ChalkColorScheme, ChalkExtras)

internal fun appearancePalette(style: ThemeStyle, dark: Boolean, enhanced: Boolean): AppearancePalette =
    when (style) {
        ThemeStyle.DEFAULT -> when {
            dark -> if (enhanced) EnhancedChalk else DefaultDark
            else -> if (enhanced) EnhancedPaper else DefaultLight
        }
        else -> worldPalette(style, dark, enhanced)
    }

internal data class Tones(
    val background: Long, val surface: Long, val variant: Long, val ink: Long, val muted: Long,
    val primary: Long, val onPrimary: Long, val selected: Long, val onSelected: Long,
    val secondary: Long, val onSecondary: Long,
    val error: Long, val onError: Long, val errorSurface: Long, val onErrorSurface: Long,
    val outline: Long, val rule: Long, val low: Long, val middle: Long, val highest: Long,
    val inverseSurface: Long, val inverseInk: Long, val inversePrimary: Long,
) {
    fun scheme(dark: Boolean): ColorScheme = (if (dark) ChalkColorScheme else PaperColorScheme).copy(
        primary = Color(primary), onPrimary = Color(onPrimary), inversePrimary = Color(inversePrimary),
        primaryContainer = Color(selected), onPrimaryContainer = Color(onSelected),
        secondary = Color(secondary), onSecondary = Color(onSecondary),
        secondaryContainer = Color(variant), onSecondaryContainer = Color(ink),
        tertiary = Color(error), onTertiary = Color(onError),
        tertiaryContainer = Color(errorSurface), onTertiaryContainer = Color(onErrorSurface),
        error = Color(error), onError = Color(onError),
        errorContainer = Color(errorSurface), onErrorContainer = Color(onErrorSurface),
        background = Color(background), onBackground = Color(ink),
        surface = Color(surface), onSurface = Color(ink),
        surfaceVariant = Color(variant), onSurfaceVariant = Color(muted),
        surfaceBright = Color(if (dark) variant else surface),
        surfaceDim = Color(if (dark) background else highest),
        surfaceContainerLowest = Color(surface), surfaceContainerLow = Color(low),
        surfaceContainer = Color(middle), surfaceContainerHigh = Color(variant), surfaceContainerHighest = Color(highest),
        inverseSurface = Color(inverseSurface), inverseOnSurface = Color(inverseInk),
        outline = Color(outline), outlineVariant = Color(rule),
    )
}

internal fun untexturedPaper(colors: ColorScheme, dark: Boolean): PaperColors =
    PaperColors(
        isChalk = dark,
        grid = Color.Transparent, marginLine = Color.Transparent, highlighter = Color.Transparent,
        tape = Color.Transparent, stamp = colors.onSurfaceVariant, cardStroke = colors.outline,
        stickyNote = colors.surfaceVariant, tornNote = colors.surfaceVariant,
        headerPaper = colors.background, headerUnderlay = colors.background,
        onStickyNote = colors.onSurface, scratch = colors.surfaceVariant,
    )

private val EnhancedPaper = Tones(
    background = 0xFFFCFAF4, surface = 0xFFFFFDF8, variant = 0xFFF1EDE3, ink = 0xFF16181B, muted = 0xFF30343A,
    primary = 0xFF183674, onPrimary = 0xFFFFFFFF, selected = 0xFFE2E9FB, onSelected = 0xFF0E1F52,
    secondary = 0xFF473A00, onSecondary = 0xFFFFFFFF,
    error = 0xFF7C221A, onError = 0xFFFFFFFF, errorSurface = 0xFFF8DED9, onErrorSurface = 0xFF50100A,
    outline = 0xFF4D535E, rule = 0xFF4D535E, low = 0xFFFFFDF8, middle = 0xFFF7F3EA, highest = 0xFFEDE7DB,
    inverseSurface = 0xFF202329, inverseInk = 0xFFFFFDF8, inversePrimary = 0xFFD2DEFF,
).scheme(false).let { colors ->
    AppearancePalette(colors.copy(secondaryContainer = Color(0xFFFFF1B4)), PaperExtras.copy(
        grid = Color(0xFFDFE2DF), marginLine = colors.error, highlighter = Color(0xFFFFE683),
        stamp = colors.error, cardStroke = colors.outline, stickyNote = Color(0xFFFFF1B4),
        tornNote = colors.surfaceVariant, headerPaper = colors.background, headerUnderlay = colors.surfaceVariant,
        onStickyNote = colors.onSurface, scratch = colors.surfaceVariant,
    ))
}

private val EnhancedChalk = Tones(
    background = 0xFF101B16, surface = 0xFF14221B, variant = 0xFF24382D, ink = 0xFFFFFFFF, muted = 0xFFE5F0E8,
    primary = 0xFFFFE99B, onPrimary = 0xFF241C00, selected = 0xFF453B14, onSelected = 0xFFFFF4C8,
    secondary = 0xFFC5E5FF, onSecondary = 0xFF071E32,
    error = 0xFFFFCEC9, onError = 0xFF2C0B08, errorSurface = 0xFF4A221D, onErrorSurface = 0xFFFFF1EE,
    outline = 0xFFAAC2B2, rule = 0xFFAAC2B2, low = 0xFF15231C, middle = 0xFF1E3026, highest = 0xFF2A3D32,
    inverseSurface = 0xFFFFFDF8, inverseInk = 0xFF16181B, inversePrimary = 0xFF473A00,
).scheme(true).let { colors ->
    AppearancePalette(colors, ChalkExtras.copy(
        grid = Color(0xFF24372E), marginLine = colors.error, highlighter = colors.primaryContainer,
        stamp = colors.error, cardStroke = colors.outline, stickyNote = colors.primaryContainer,
        tornNote = colors.surfaceVariant, headerPaper = colors.background, headerUnderlay = colors.surfaceVariant,
        onStickyNote = colors.onPrimaryContainer, scratch = colors.surfaceVariant,
    ))
}

package com.moge.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.moge.app.data.prefs.ThemeStyle

@Immutable
internal data class AppearancePalette(
    val colors: ColorScheme,
    val paper: PaperColors,
    val editorial: EditorialColors? = null,
    val frame: FrameColors? = null,
    val keyin: KeyinColors? = null,
)

@Immutable
internal data class EditorialColors(
    val titleTab: Color,
    val toolWell: Color,
    val navigationEdge: Color,
    val rule: Color,
    val outline: Color,
    val accent: Color,
    val ambientLight: Color,
    val ambientShade: Color,
    val insetShade: Color,
    val enhanced: Boolean,
)

private val DefaultLight = AppearancePalette(PaperColorScheme, PaperExtras)
private val DefaultDark = AppearancePalette(ChalkColorScheme, ChalkExtras)

internal fun appearancePalette(style: ThemeStyle, dark: Boolean, enhanced: Boolean): AppearancePalette =
    when (style) {
        ThemeStyle.DEFAULT -> when {
            dark -> if (enhanced) EnhancedChalk else DefaultDark
            else -> if (enhanced) EnhancedPaper else DefaultLight
        }
        ThemeStyle.PLAIN_PAPER -> when {
            dark -> if (enhanced) EnhancedPlainDark else PlainDark
            else -> if (enhanced) EnhancedPlainLight else PlainLight
        }
        ThemeStyle.FRAME -> framePalette(dark, enhanced)
        ThemeStyle.KEYIN -> keyinPalette(dark, enhanced)
        ThemeStyle.VERMILION, ThemeStyle.INDIGO -> recordingPalette(style, enhanced)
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

private fun plainPalette(tones: Tones, dark: Boolean, enhanced: Boolean): AppearancePalette {
    val colors = tones.scheme(dark)
    val editorial = EditorialColors(
        titleTab = if (enhanced) colors.surface else if (dark) Color(0xFF2C3748) else Color(0xFFEFE9DE),
        toolWell = if (enhanced) colors.surfaceVariant else if (dark) Color(0xFF252E3D) else Color(0xFFEDE9E1),
        navigationEdge = if (enhanced) colors.outline else if (dark) Color(0xFF79869A) else Color(0xFFA89B88),
        rule = colors.outlineVariant,
        outline = colors.outline,
        accent = colors.primary,
        ambientLight = if (dark) Color(0x45637B9E) else Color(0xC7FFFCEF),
        ambientShade = if (dark) Color(0x5E000000) else Color(0x175E4932),
        insetShade = if (dark) Color(0x66000000) else Color(0x26412F1C),
        enhanced = enhanced,
    )
    return AppearancePalette(colors, untexturedPaper(colors, dark), editorial)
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

private val PlainLight = plainPalette(Tones(
    background = 0xFFF7F6F2, surface = 0xFFFFFDFC, variant = 0xFFECEEF1, ink = 0xFF1B2028, muted = 0xFF525C6C,
    primary = 0xFF2E478E, onPrimary = 0xFFFFFFFF, selected = 0xFFE1E9FF, onSelected = 0xFF162A62,
    secondary = 0xFF4A5464, onSecondary = 0xFFFFFFFF,
    error = 0xFF9B2E38, onError = 0xFFFFFFFF, errorSurface = 0xFFF9DFE3, onErrorSurface = 0xFF631822,
    outline = 0xFF6D7685, rule = 0xFFD8D4CA, low = 0xFFF8F8F6, middle = 0xFFF0F1F3, highest = 0xFFE3E6EB,
    inverseSurface = 0xFF202631, inverseInk = 0xFFEBEFF8, inversePrimary = 0xFFB6C7FF,
), dark = false, enhanced = false)

private val PlainDark = plainPalette(Tones(
    background = 0xFF161A22, surface = 0xFF202631, variant = 0xFF2C3443, ink = 0xFFEBEFF8, muted = 0xFFB8C1D1,
    primary = 0xFFB6C7FF, onPrimary = 0xFF18264D, selected = 0xFF2D3F70, onSelected = 0xFFEDF2FF,
    secondary = 0xFFC0CADA, onSecondary = 0xFF1A2436,
    error = 0xFFFFB5BB, onError = 0xFF3B1018, errorSurface = 0xFF5A2630, onErrorSurface = 0xFFFFE1E4,
    outline = 0xFF8995AA, rule = 0xFF4E5868, low = 0xFF1C222C, middle = 0xFF242C39, highest = 0xFF343E4E,
    inverseSurface = 0xFFEBEFF8, inverseInk = 0xFF1B2028, inversePrimary = 0xFF2E478E,
), dark = true, enhanced = false)

private val EnhancedPlainLight = plainPalette(Tones(
    background = 0xFFFFFFFF, surface = 0xFFFFFFFF, variant = 0xFFEBEEF4, ink = 0xFF101319, muted = 0xFF28313F,
    primary = 0xFF183B8C, onPrimary = 0xFFFFFFFF, selected = 0xFFDCE7FF, onSelected = 0xFF102452,
    secondary = 0xFF273143, onSecondary = 0xFFFFFFFF,
    error = 0xFF781725, onError = 0xFFFFFFFF, errorSurface = 0xFFF4DADF, onErrorSurface = 0xFF490C16,
    outline = 0xFF4B5668, rule = 0xFF4B5668, low = 0xFFFFFFFF, middle = 0xFFF3F5FA, highest = 0xFFE1E7F1,
    inverseSurface = 0xFF11151D, inverseInk = 0xFFFFFFFF, inversePrimary = 0xFFD2DEFF,
), dark = false, enhanced = true)

private val EnhancedPlainDark = plainPalette(Tones(
    background = 0xFF0B0D12, surface = 0xFF11151D, variant = 0xFF202633, ink = 0xFFFFFFFF, muted = 0xFFE4ECFB,
    primary = 0xFFD2DEFF, onPrimary = 0xFF071026, selected = 0xFF23335E, onSelected = 0xFFFFFFFF,
    secondary = 0xFFE4ECFB, onSecondary = 0xFF0F182B,
    error = 0xFFFFCDD2, onError = 0xFF2B0710, errorSurface = 0xFF4E1F2A, onErrorSurface = 0xFFFFFFFF,
    outline = 0xFFA9B7CE, rule = 0xFFA9B7CE, low = 0xFF10141C, middle = 0xFF151C28, highest = 0xFF252F42,
    inverseSurface = 0xFFFFFFFF, inverseInk = 0xFF101319, inversePrimary = 0xFF183B8C,
), dark = true, enhanced = true)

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

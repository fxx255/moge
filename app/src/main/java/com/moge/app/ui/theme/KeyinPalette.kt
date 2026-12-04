package com.moge.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

@Immutable
internal data class KeyinColors(
    val plaque: Color,
    val edge: Color,
    val rimLight: Color,
    val rimDark: Color,
    val faceLight: Color,
    val faceShade: Color,
    val wellShade: Color,
    val wellLight: Color,
    val seam: Color,
    val lip: Color,
    val shadow: Color,
    val selectedPaper: Color,
    val enhanced: Boolean,
)

internal object KeyinStyle {
    val titleRadius = 10.dp
    val titleContentInset = 8.dp
    val reliefInset = 3.dp
    val outline = 1.dp
    val enhancedOutline = 2.dp
    val markWidth = 5.dp
    val markHeight = 22.dp
    val panelElevation = 3.dp
    const val composerShadowStrength = 0.38f
}

internal fun keyinPalette(dark: Boolean, enhanced: Boolean): AppearancePalette = when {
    dark && enhanced -> KeyinEnhancedDark
    enhanced -> KeyinEnhancedLight
    dark -> KeyinDark
    else -> KeyinLight
}

private fun keyinPalette(tones: Tones, dark: Boolean, enhanced: Boolean): AppearancePalette {
    val colors = tones.scheme(dark)
    val plaque = when {
        dark && enhanced -> Color(0xFF33241C)
        enhanced -> Color(0xFFEFE2D6)
        dark -> Color(0xFF3A302A)
        else -> Color(0xFFE7DED2)
    }
    fun paired(light: Long, shadow: Long) = Color(if (dark) shadow else light)
    val relief = KeyinColors(
        plaque = plaque,
        edge = if (!dark && !enhanced) Color(0xFF756252) else colors.outline,
        rimLight = paired(0xFFFFFAF1, 0xFF816A5B),
        rimDark = paired(0xFFBBA48F, 0xFF28201D),
        faceLight = paired(0xFFEFE5D8, 0xFF483A31),
        faceShade = paired(0xFFDED0C1, 0xFF312722),
        wellShade = paired(0xFFA38B76, 0xFF18110E),
        wellLight = paired(0xFFFFF6E9, 0xFF7E6555),
        seam = if (enhanced) colors.outline else paired(0xFFDFD2C4, 0xFF483A33),
        lip = if (enhanced) Color.Transparent else paired(0xFFFFFDF8, 0xFF4E4038),
        shadow = if (enhanced) Color.Transparent else paired(0x215F402B, 0x52000000),
        selectedPaper = if (enhanced) colors.primaryContainer else
            lerp(colors.surface, colors.primaryContainer, 0.42f),
        enhanced = enhanced,
    )
    return AppearancePalette(colors, untexturedPaper(colors, dark).copy(cardStroke = relief.seam), keyin = relief)
}

private val KeyinLight = keyinPalette(Tones(
    background = 0xFFF4EFE7, surface = 0xFFFFFAF4, variant = 0xFFECE3D8, ink = 0xFF28231F, muted = 0xFF51443B,
    primary = 0xFF81382C, onPrimary = 0xFFFFFFFF, selected = 0xFFF3DFD6, onSelected = 0xFF402019,
    secondary = 0xFF5E493B, onSecondary = 0xFFFFFFFF,
    error = 0xFF891D31, onError = 0xFFFFFFFF, errorSurface = 0xFFF9E4E7, onErrorSurface = 0xFF64192A,
    outline = 0xFF806D5D, rule = 0xFFCBBAAB, low = 0xFFF9F3EB, middle = 0xFFF2E9DF, highest = 0xFFE8DACC,
    inverseSurface = 0xFF28231F, inverseInk = 0xFFFFFAF4, inversePrimary = 0xFFF3AE9A,
), dark = false, enhanced = false)

private val KeyinDark = keyinPalette(Tones(
    background = 0xFF1D1917, surface = 0xFF26201D, variant = 0xFF342B26, ink = 0xFFF4E9DC, muted = 0xFFE0CBBB,
    primary = 0xFFF3AE9A, onPrimary = 0xFF2F1812, selected = 0xFF52332C, onSelected = 0xFFFFE8DC,
    secondary = 0xFFDDC1AC, onSecondary = 0xFF211811,
    error = 0xFFFFB6C0, onError = 0xFF351016, errorSurface = 0xFF50252E, onErrorSurface = 0xFFFFDFE4,
    outline = 0xFFBA9B87, rule = 0xFF654F43, low = 0xFF221C19, middle = 0xFF2B241F, highest = 0xFF42352E,
    inverseSurface = 0xFFF4E9DC, inverseInk = 0xFF26201D, inversePrimary = 0xFF81382C,
), dark = true, enhanced = false)

private val KeyinEnhancedLight = keyinPalette(Tones(
    background = 0xFFFFFBF6, surface = 0xFFFFFFFF, variant = 0xFFF2E8DE, ink = 0xFF1A1410, muted = 0xFF3D2B22,
    primary = 0xFF67271D, onPrimary = 0xFFFFFFFF, selected = 0xFFF6DED0, onSelected = 0xFF35120C,
    secondary = 0xFF403023, onSecondary = 0xFFFFFFFF,
    error = 0xFF6C1225, onError = 0xFFFFFFFF, errorSurface = 0xFFF9E4E7, onErrorSurface = 0xFF370811,
    outline = 0xFF624B3D, rule = 0xFF9B7B65, low = 0xFFFBF1E8, middle = 0xFFF7EDE4, highest = 0xFFEBDDD1,
    inverseSurface = 0xFF1A1410, inverseInk = 0xFFFFFFFF, inversePrimary = 0xFFFFC9B6,
), dark = false, enhanced = true)

private val KeyinEnhancedDark = keyinPalette(Tones(
    background = 0xFF120D0B, surface = 0xFF1D1511, variant = 0xFF30211A, ink = 0xFFFFF7EE, muted = 0xFFF7E3D2,
    primary = 0xFFFFC9B6, onPrimary = 0xFF2B130E, selected = 0xFF44271F, onSelected = 0xFFFFF6EF,
    secondary = 0xFFEAD2BC, onSecondary = 0xFF1A110C,
    error = 0xFFFFC7CB, onError = 0xFF290C12, errorSurface = 0xFF3A1A22, onErrorSurface = 0xFFFFF2F4,
    outline = 0xFFDABB9F, rule = 0xFF9E7C68, low = 0xFF19110E, middle = 0xFF241914, highest = 0xFF3A2B22,
    inverseSurface = 0xFFFFF7EE, inverseInk = 0xFF1D1511, inversePrimary = 0xFF67271D,
), dark = true, enhanced = true)

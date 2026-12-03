package com.moge.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
internal data class FrameColors(
    val navigationEdge: Color,
    val stroke: Dp,
    val cardBorderWidth: Dp,
    val ambientLight: Color,
    val dialogElevation: Dp,
    val dropdownElevation: Dp,
)

internal fun framePalette(dark: Boolean, enhanced: Boolean): AppearancePalette = when {
    dark && enhanced -> EnhancedFrameDark
    enhanced -> EnhancedFrameLight
    dark -> FrameDark
    else -> FrameLight
}

private fun framePalette(tones: Tones, edge: Long, dark: Boolean, enhanced: Boolean): AppearancePalette {
    val colors = tones.scheme(dark)
    return AppearancePalette(colors, untexturedPaper(colors, dark), frame = FrameColors(
        navigationEdge = Color(edge),
        stroke = if (enhanced) 2.dp else 1.dp,
        cardBorderWidth = 1.dp,
        ambientLight = colors.surface.copy(alpha = if (enhanced) 0f else 0.08f),
        dialogElevation = if (enhanced) 0.dp else 12.dp,
        dropdownElevation = if (enhanced) 0.dp else 6.dp,
    ))
}

private val FrameLight = framePalette(Tones(
    background = 0xFFEFF5F4, surface = 0xFFFAFDFC, variant = 0xFFDFECE9, ink = 0xFF142B2B, muted = 0xFF405E5C,
    primary = 0xFF145B55, onPrimary = 0xFFFFFFFF, selected = 0xFFD3E7E3, onSelected = 0xFF153B37,
    secondary = 0xFF405E5C, onSecondary = 0xFFFFFFFF,
    error = 0xFF8B2034, onError = 0xFFFFFFFF, errorSurface = 0xFFF9E5E9, onErrorSurface = 0xFF572131,
    outline = 0xFF5E7C75, rule = 0xFFBDD2CD, low = 0xFFF4F9F8, middle = 0xFFEAF2F0, highest = 0xFFD2E3E0,
    inverseSurface = 0xFF142B2B, inverseInk = 0xFFFAFDFC, inversePrimary = 0xFF8BDCC9,
), edge = 0xFF54736D, dark = false, enhanced = false)

private val FrameDark = framePalette(Tones(
    background = 0xFF111D1F, surface = 0xFF182628, variant = 0xFF263D3E, ink = 0xFFEDF8F6, muted = 0xFFACC8C3,
    primary = 0xFF8BDCC9, onPrimary = 0xFF0C2927, selected = 0xFF254945, onSelected = 0xFFE3F8F2,
    secondary = 0xFFACC8C3, onSecondary = 0xFF142B2B,
    error = 0xFFFFB7C6, onError = 0xFF380B1A, errorSurface = 0xFF512333, onErrorSurface = 0xFFFFDCE5,
    outline = 0xFF789D96, rule = 0xFF38605A, low = 0xFF142123, middle = 0xFF1D3030, highest = 0xFF2C4645,
    inverseSurface = 0xFFEDF8F6, inverseInk = 0xFF182628, inversePrimary = 0xFF145B55,
), edge = 0xFF739994, dark = true, enhanced = false)

private val EnhancedFrameLight = framePalette(Tones(
    background = 0xFFF8FFFE, surface = 0xFFFFFFFF, variant = 0xFFE0F2ED, ink = 0xFF071F1E, muted = 0xFF203F3B,
    primary = 0xFF063F38, onPrimary = 0xFFFFFFFF, selected = 0xFFDBF3EC, onSelected = 0xFF092B26,
    secondary = 0xFF203F3B, onSecondary = 0xFFFFFFFF,
    error = 0xFF6D0D24, onError = 0xFFFFFFFF, errorSurface = 0xFFF9E4E9, onErrorSurface = 0xFF3B1020,
    outline = 0xFF31534D, rule = 0xFF52756D, low = 0xFFF1FCF9, middle = 0xFFEAF8F4, highest = 0xFFD2EDE6,
    inverseSurface = 0xFF071F1E, inverseInk = 0xFFFFFFFF, inversePrimary = 0xFF9DEFDB,
), edge = 0xFF31534D, dark = false, enhanced = true)

private val EnhancedFrameDark = framePalette(Tones(
    background = 0xFF081414, surface = 0xFF0D1C1C, variant = 0xFF16302E, ink = 0xFFF2FFFC, muted = 0xFFBFDFD8,
    primary = 0xFF9DEFDB, onPrimary = 0xFF052724, selected = 0xFF163C35, onSelected = 0xFFF0FFFA,
    secondary = 0xFFBFDFD8, onSecondary = 0xFF081D1B,
    error = 0xFFFFC5D0, onError = 0xFF330916, errorSurface = 0xFF482030, onErrorSurface = 0xFFFFF7F9,
    outline = 0xFFA2C5BB, rule = 0xFF7EA49C, low = 0xFF0A1817, middle = 0xFF102623, highest = 0xFF203F39,
    inverseSurface = 0xFFF2FFFC, inverseInk = 0xFF0D1C1C, inversePrimary = 0xFF063F38,
), edge = 0xFFA2C5BB, dark = true, enhanced = true)

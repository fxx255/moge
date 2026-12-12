package com.moge.app.ui.theme

import android.graphics.Typeface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moge.app.data.prefs.AppFont
import com.moge.app.data.prefs.ThemeStyle

/** The preference keys belong to existing installs. Only presentation knows their new identities. */
internal enum class World(val font: AppFont, radius: Int) {
    Garden(AppFont.WENKAI, 18), Orbit(AppFont.SYSTEM, 10), Port(AppFont.ROUNDED, 9),
    Form(AppFont.SYSTEM, 4), Tide(AppFont.SYSTEM, 25);

    val shapes = Shapes(
        extraSmall = RoundedCornerShape((radius / 3).coerceAtLeast(3).dp),
        small = RoundedCornerShape((radius / 2).coerceAtLeast(4).dp),
        medium = RoundedCornerShape(radius.dp), large = RoundedCornerShape((radius + 3).dp),
        extraLarge = RoundedCornerShape((radius + 6).dp),
    )
}

private data class Inks(
    val world: World, val page: Long, val surface: Long, val soft: Long, val text: Long,
    val muted: Long, val accent: Long, val onAccent: Long, val strongText: Long, val strongAccent: Long,
)

private fun inks(style: ThemeStyle, dark: Boolean): Inks = when (style) {
    ThemeStyle.DEFAULT -> error("Paper and chalk have their own color schemes")
    ThemeStyle.PLAIN_PAPER -> if (dark) Inks(World.Garden, 0xFF0B241F, 0xFF18372E, 0xFF26473B, 0xFFF2F4DC,
        0xFFC5D0C3, 0xFFC2E6A2, 0xFF123024, 0xFFFFFFFF, 0xFFECFFDC)
    else Inks(World.Garden, 0xFFF9F7ED, 0xFFFFFDF6, 0xFFE2ECD9, 0xFF1C3D31,
        0xFF495D4D, 0xFF275C42, 0xFFFFFFFF, 0xFF062A18, 0xFF073B22)
    ThemeStyle.FRAME -> if (dark) Inks(World.Orbit, 0xFF091327, 0xFF0F2039, 0xFF1E3350, 0xFFF6F3E9,
        0xFFB8C8DF, 0xFFF1D39B, 0xFF102042, 0xFFFFFFFF, 0xFFFFE7BD)
    else Inks(World.Orbit, 0xFFF1F4FA, 0xFFFBFCFF, 0xFFDCE7F5, 0xFF122D51,
        0xFF415773, 0xFF244E7C, 0xFFFFFFFF, 0xFF08192A, 0xFF0C2F59)
    ThemeStyle.KEYIN -> if (dark) Inks(World.Port, 0xFF14183E, 0xFF262856, 0xFF383663, 0xFFFFF7DC,
        0xFFD3D8F2, 0xFFFFD885, 0xFF321C3C, 0xFFFFFFFF, 0xFFFFE5AD)
    else Inks(World.Port, 0xFFDCEEFA, 0xFFFFF9E8, 0xFFFFE6B9, 0xFF183452,
        0xFF35425C, 0xFF933723, 0xFFFFFFFF, 0xFF0A2040, 0xFF702111)
    ThemeStyle.VERMILION -> if (dark) Inks(World.Form, 0xFF1C1C1B, 0xFF1C1C1B, 0xFF393936, 0xFFF8F5E9,
        0xFFD0CEC4, 0xFFFFCD3F, 0xFF191918, 0xFFFFFFFF, 0xFFFFDD69)
    else Inks(World.Form, 0xFFF7F3E8, 0xFFF7F3E8, 0xFFEAE4D6, 0xFF191918,
        0xFF53524D, 0xFF193C9D, 0xFFFFFFFF, 0xFF101010, 0xFF0A2679)
    ThemeStyle.INDIGO -> if (dark) Inks(World.Tide, 0xFF041629, 0xFF0E2941, 0xFF133952, 0xFFECFBFF,
        0xFFBDDEEC, 0xFF87EBFB, 0xFF06233B, 0xFFFFFFFF, 0xFFB8F8FF)
    else Inks(World.Tide, 0xFFDFEDF9, 0xFFF7FCFF, 0xFFD4EAF5, 0xFF123751,
        0xFF38566E, 0xFF07577E, 0xFFFFFFFF, 0xFF001F33, 0xFF013954)
}

internal fun worldPalette(style: ThemeStyle, dark: Boolean, enhanced: Boolean): AppearancePalette = with(inks(style, dark)) {
    val foreground = if (enhanced) strongText else text
    val action = if (enhanced) strongAccent else accent
    val secondary = when (world) {
        World.Orbit -> if (dark) (if (enhanced) strongAccent else 0xFFE9C48B) else (if (enhanced) 0xFF573300 else 0xFF845518)
        World.Form -> if (dark) (if (enhanced) 0xFFFFB9AD else 0xFFFF8978) else (if (enhanced) 0xFF781812 else 0xFFAD2A1C)
        else -> action
    }
    val outline = when {
        enhanced || world == World.Form -> foreground
        world == World.Port -> if (dark) 0xFFB4B5EB else foreground
        else -> muted
    }
    val variant = if (enhanced && world == World.Garden && dark) 0xFF173B2E else soft
    val inverse = inks(style, !dark)
    val colors = Tones(
        background = page, surface = surface, variant = variant, ink = foreground, muted = if (enhanced) foreground else muted,
        primary = action, onPrimary = onAccent, selected = variant, onSelected = foreground,
        secondary = secondary, onSecondary = onAccent,
        error = if (dark) 0xFFFFC5BC else 0xFF861528, onError = if (dark) 0xFF32040A else 0xFFFFFFFF,
        errorSurface = if (dark) 0xFF4A1721 else 0xFFFFE1DC, onErrorSurface = if (dark) 0xFFFFF0EB else 0xFF58071B,
        outline = outline, rule = outline, low = page, middle = surface, highest = variant,
        inverseSurface = inverse.page, inverseInk = inverse.text, inversePrimary = inverse.accent,
    ).scheme(dark).let { scheme ->
        scheme.copy(surfaceTint = scheme.primary, surfaceContainerLow = lerp(scheme.surface, scheme.background, .45f),
            outlineVariant = if (enhanced) scheme.outline else lerp(scheme.surface, scheme.onSurface, .24f))
    }
    val paper = untexturedPaper(colors, dark).copy(
        scratch = colors.surface, cardStroke = colors.outlineVariant,
        onStickyNote = if (world == World.Tide) colors.onPrimary else colors.onSurface,
        stickyNote = if (world == World.Tide) colors.primary else colors.surfaceVariant,
    )
    AppearancePalette(colors, paper, world)
}

@Composable
internal fun worldTypography(world: World?, requested: AppFont, typeface: Typeface, language: String): Typography {
    if (world == null) return typographyWithFont(if (requested == AppFont.SYSTEM) null else appFontFamily(typeface), language)
    val family = if (typeface == Typeface.DEFAULT) FontFamily.Default else appFontFamily(typeface)
    val display = when {
        requested != AppFont.SYSTEM -> family
        world == World.Orbit -> appFontFamily(rememberAppTypeface(AppFont.SOURCE_SERIF))
        world == World.Tide -> appFontFamily(rememberAppTypeface(AppFont.ROUNDED))
        else -> family
    }
    val weight = if (world == World.Form) FontWeight.Black else FontWeight.Bold
    return with(typographyWithFont(family, language)) {
        copy(titleLarge = titleLarge.copy(fontFamily = display, fontWeight = weight),
            titleMedium = titleMedium.copy(fontFamily = display, fontWeight = weight),
            headlineMedium = headlineMedium.copy(fontFamily = display, fontWeight = weight),
            labelLarge = labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = if (world == World.Garden) 17.sp else 15.sp))
    }
}

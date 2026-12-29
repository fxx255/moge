package com.moge.app.ui.theme

import androidx.compose.runtime.remember
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import com.moge.app.data.prefs.Appearance
import com.moge.app.data.prefs.AppFont
import com.moge.app.data.prefs.AppLanguage
import com.moge.app.data.prefs.DisplaySettings
import com.moge.app.data.prefs.ListMarkerSettings
import com.moge.app.data.prefs.ThemeContrast
import com.moge.app.data.prefs.ThemePreferences
import com.moge.app.imaging.FigurePaper
import com.moge.app.ui.localization.AppLanguageProvider

val LocalPaperColors = staticCompositionLocalOf { PaperExtras }
internal val LocalThemePreferences = staticCompositionLocalOf { ThemePreferences() }
private val LocalWorld = staticCompositionLocalOf<World?> { null }
private val LocalFigurePaper = staticCompositionLocalOf { FigurePaper.LIGHT }
private val LocalEnhancedContrast = staticCompositionLocalOf { false }

// Slightly softer controls retain the paper theme's restrained geometry.
internal val MogeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

/** 按「外观」设置和系统深浅色决定是否用黑板主题。 */
fun usesChalk(appearance: Appearance, systemDark: Boolean): Boolean = when (appearance) {
    Appearance.SYSTEM -> systemDark
    Appearance.PAPER -> false
    Appearance.CHALK -> true
}

@Composable
fun MogeTheme(
    appearance: Appearance = Appearance.SYSTEM,
    font: AppFont = AppFont.SYSTEM,
    language: AppLanguage = AppLanguage.SIMPLIFIED_CHINESE,
    bodyTextSizeSp: Int = DisplaySettings.DEFAULT_BODY_TEXT_SIZE_SP,
    uiScalePercent: Int = DisplaySettings.DEFAULT_UI_SCALE_PERCENT,
    listMarkers: ListMarkerSettings = ListMarkerSettings(),
    content: @Composable () -> Unit,
) {
    val chalk = usesChalk(appearance, isSystemInDarkTheme())
    val preferences = LocalThemePreferences.current
    val enhanced = preferences.contrast == ThemeContrast.ENHANCED || rememberSystemContrast()
    val palette = remember(preferences.style, chalk, enhanced) { appearancePalette(preferences.style, chalk, enhanced) }
    val motionEnabled = rememberPaperMotionEnabled()
    val face = if (font == AppFont.SYSTEM) palette.world?.font ?: font else font
    val typeface = rememberAppTypeface(face)
    AppDisplayScale(bodyTextSizeSp, uiScalePercent) {
        AppLanguageProvider(language) {
            CompositionLocalProvider(
                LocalAppTypeface provides typeface,
                LocalListMarkerSettings provides listMarkers.normalized(),
                LocalPaperColors provides palette.paper,
                LocalFigurePaper provides remember(palette, enhanced) { palette.figurePaper(enhanced) },
                LocalWorld provides palette.world,
                LocalEnhancedContrast provides enhanced,
                LocalPaperMotionEnabled provides motionEnabled,
            ) {
                MaterialTheme(
                    colorScheme = palette.colors,
                    typography = worldTypography(palette.world, font, typeface, language.tag),
                    shapes = palette.world?.shapes ?: MogeShapes,
                    content = content,
                )
            }
        }
    }
}

object MogeTheme {
    val motionEnabled: Boolean
        @Composable @ReadOnlyComposable get() = LocalPaperMotionEnabled.current
    /** Opening, progress illustrations and figure playback are never essential for navigation. */
    internal val decorativeMotion: Boolean
        @Composable @ReadOnlyComposable get() = motionEnabled && !enhancedContrast
    val paper: PaperColors
        @Composable @ReadOnlyComposable get() = LocalPaperColors.current
    internal val figurePaper: FigurePaper
        @Composable @ReadOnlyComposable get() = LocalFigurePaper.current
    internal val world: World?
        @Composable @ReadOnlyComposable get() = LocalWorld.current
    internal val enhancedContrast: Boolean
        @Composable @ReadOnlyComposable get() = LocalEnhancedContrast.current
}

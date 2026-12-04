package com.moge.app.ui.theme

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
import com.moge.app.ui.localization.AppLanguageProvider

val LocalPaperColors = staticCompositionLocalOf { PaperExtras }
internal val LocalThemePreferences = staticCompositionLocalOf { ThemePreferences() }
private val LocalEditorialColors = staticCompositionLocalOf<EditorialColors?> { null }
private val LocalFrameColors = staticCompositionLocalOf<FrameColors?> { null }
private val LocalKeyinColors = staticCompositionLocalOf<KeyinColors?> { null }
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
    val palette = appearancePalette(preferences.style, chalk, enhanced)
    val motionEnabled = rememberPaperMotionEnabled()
    val typeface = rememberAppTypeface(font)
    AppDisplayScale(bodyTextSizeSp, uiScalePercent) {
        AppLanguageProvider(language) {
            CompositionLocalProvider(
                LocalAppTypeface provides typeface,
                LocalListMarkerSettings provides listMarkers.normalized(),
                LocalPaperColors provides palette.paper,
                LocalEditorialColors provides palette.editorial,
                LocalFrameColors provides palette.frame,
                LocalKeyinColors provides palette.keyin,
                LocalEnhancedContrast provides enhanced,
                LocalPaperMotionEnabled provides motionEnabled,
            ) {
                MaterialTheme(
                    colorScheme = palette.colors,
                    typography = typographyWithFont(if (font == AppFont.SYSTEM) null else appFontFamily(typeface), language.tag),
                    shapes = MogeShapes,
                    content = content,
                )
            }
        }
    }
}

object MogeTheme {
    val motionEnabled: Boolean
        @Composable @ReadOnlyComposable get() = LocalPaperMotionEnabled.current
    val paper: PaperColors
        @Composable @ReadOnlyComposable get() = LocalPaperColors.current
    internal val editorial: EditorialColors?
        @Composable @ReadOnlyComposable get() = LocalEditorialColors.current
    internal val frame: FrameColors?
        @Composable @ReadOnlyComposable get() = LocalFrameColors.current
    internal val keyin: KeyinColors?
        @Composable @ReadOnlyComposable get() = LocalKeyinColors.current
    internal val enhancedContrast: Boolean
        @Composable @ReadOnlyComposable get() = LocalEnhancedContrast.current
}

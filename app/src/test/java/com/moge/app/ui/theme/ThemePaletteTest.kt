package com.moge.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.moge.app.data.prefs.ThemeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePaletteTest {
    @Test
    fun normalDefaultUsesOriginalColorAndPaperObjects() {
        val light = appearancePalette(ThemeStyle.DEFAULT, dark = false, enhanced = false)
        val dark = appearancePalette(ThemeStyle.DEFAULT, dark = true, enhanced = false)
        assertSame(PaperColorScheme, light.colors)
        assertSame(ChalkColorScheme, dark.colors)
        assertSame(PaperExtras, light.paper)
        assertSame(ChalkExtras, dark.paper)
        assertNull(light.editorial)
        assertNull(dark.editorial)
        assertNull(light.keyin)
        assertNull(dark.keyin)
    }

    @Test
    fun keyinPlaqueAndPressedSelectionRemainLegibleInEveryMode() {
        for (dark in listOf(false, true)) for (enhanced in listOf(false, true)) {
            val appearance = appearancePalette(ThemeStyle.KEYIN, dark, enhanced)
            val keyin = requireNotNull(appearance.keyin)
            val colors = appearance.colors
            val threshold = if (enhanced) 7.0 else 4.5
            val pressed = colors.onBackground.copy(alpha = 0.14f).compositeOver(keyin.plaque)
            for (base in listOf(keyin.plaque, pressed) +
                (if (enhanced) emptyList() else listOf(keyin.faceLight, keyin.faceShade, keyin.wellLight))) {
                checkContrast(colors.onBackground, base, threshold, "Keyin title dark=$dark enhanced=$enhanced")
            }
            val pressedCard = colors.onPrimaryContainer.copy(alpha = 0.12f).compositeOver(keyin.selectedPaper)
            checkContrast(colors.onSurfaceVariant, pressedCard, threshold, "Keyin pressed card")
            checkContrast(colors.primary, pressedCard, 3.0, "Keyin pressed selection mark")
            checkContrast(keyin.edge, pressed, 3.0, "Keyin pressed outline")
        }
    }

    @Test
    fun plainPaperAndEnhancedPalettesMeetTheirTextAndControlThresholds() {
        val modes = listOf(false, true)
        for (style in ThemeStyle.entries) for (dark in modes) for (enhanced in modes) {
            if (style == ThemeStyle.DEFAULT && !enhanced) continue
            val palette = appearancePalette(style, dark, enhanced)
            val colors = palette.colors
            val description = "$style dark=$dark enhanced=$enhanced"
            val textRatio = if (enhanced) 7.0 else 4.5
            val selected = if (palette.editorial != null) colors.surfaceVariant else colors.primaryContainer
            assertEquals(style.recordingThemeDark ?: dark, palette.paper.isChalk)
            val textPairs = mapOf(
                "body" to (colors.onBackground to colors.background),
                "secondary text" to (colors.onSurfaceVariant to colors.surfaceContainerHighest),
                "placeholder" to (colors.onSurfaceVariant to palette.paper.scratch),
                "selected history" to (colors.onSurfaceVariant to selected),
                "selected filter" to (colors.onPrimaryContainer to colors.primaryContainer),
                "note" to (palette.paper.onStickyNote to palette.paper.stickyNote),
                "action" to (colors.onPrimary to colors.primary),
                "danger" to (colors.onError to colors.error),
                "selected link" to (colors.primary to colors.primary.copy(alpha = if (enhanced) .07f else .12f)
                    .compositeOver(colors.surfaceContainerHighest)),
            )
            for ((name, pair) in textPairs) checkContrast(pair.first, pair.second, textRatio, "$description $name")
            checkContrast(colors.outline, palette.paper.scratch, 3.0, "$description input boundary")
            if (palette.editorial != null) {
                checkContrast(colors.onBackground, palette.editorial.titleTab, textRatio, "$description title")
                checkContrast(colors.onBackground, palette.editorial.toolWell, 3.0, "$description tool icons")
                checkContrast(colors.primary, selected, 3.0, "$description index marker")
            }
        }
    }

    private fun checkContrast(ink: Color, background: Color, minimum: Double, name: String) {
        val levels = listOf(ink.luminance(), background.luminance()).sorted()
        val ratio = (levels[1] + 0.05) / (levels[0] + 0.05)
        assertTrue("$name: $ratio < $minimum", ratio >= minimum)
    }
}

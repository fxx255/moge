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
        assertNull(light.world)
        assertNull(dark.world)
    }

    @Test
    fun existingKeysSelectFiveDistinctWorldsWithoutForcingDayOrNight() {
        val styles = ThemeStyle.entries.filterNot { it == ThemeStyle.DEFAULT }
        val expected = listOf(World.Garden, World.Orbit, World.Port, World.Form, World.Tide)
        for (dark in listOf(false, true)) for (enhanced in listOf(false, true)) {
            val palettes = styles.map { appearancePalette(it, dark, enhanced) }
            assertEquals(expected, palettes.map { it.world })
            assertEquals(5, palettes.map { it.colors.background }.distinct().size)
            assertTrue(palettes.all { it.paper.isChalk == dark && it.paper.grid == Color.Transparent })
        }
    }

    @Test
    fun keyinPlaqueAndPressedSelectionRemainLegibleInEveryMode() {
        for (dark in listOf(false, true)) for (enhanced in listOf(false, true)) {
            val appearance = appearancePalette(ThemeStyle.KEYIN, dark, enhanced)
            val colors = appearance.colors
            val threshold = if (enhanced) 7.0 else 4.5
            val pressed = colors.onBackground.copy(alpha = 0.14f).compositeOver(colors.surface)
            for (base in listOf(colors.surface, pressed) +
                (if (enhanced) emptyList() else listOf(colors.surfaceVariant, colors.background))) {
                checkContrast(colors.onBackground, base, threshold, "Keyin title dark=$dark enhanced=$enhanced")
            }
            val pressedCard = colors.onPrimaryContainer.copy(alpha = 0.12f).compositeOver(colors.primaryContainer)
            checkContrast(colors.onSurfaceVariant, pressedCard, threshold, "Keyin pressed card")
            checkContrast(colors.primary, pressedCard, 3.0, "Keyin pressed selection mark")
            checkContrast(colors.outline, pressed, 3.0, "Keyin pressed outline")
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
            val selected = colors.primaryContainer
            assertEquals(dark, palette.paper.isChalk)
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
            if (palette.world != null) {
                checkContrast(colors.onBackground, colors.surface, textRatio, "$description title")
                checkContrast(colors.onBackground, colors.surfaceVariant, 3.0, "$description tool icons")
                checkContrast(colors.secondary, colors.surface, textRatio, "$description label")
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

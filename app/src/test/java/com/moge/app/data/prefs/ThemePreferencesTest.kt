package com.moge.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThemePreferencesTest {
    @Test
    fun savedStyleAndContrastDoNotReplaceTheExistingModeOrOtherPreferences() = runBlocking {
        IsolatedSettingsStore(ApplicationProvider.getApplicationContext<Context>()).use { fixture ->
            val repository = fixture.repository
            repository.setAppearance(Appearance.CHALK)
            repository.setNickname("Reader")
            assertEquals(ThemePreferences(), repository.themedSettings.first().theme)

            repository.setThemeStyle(ThemeStyle.PLAIN_PAPER)
            repository.setThemeContrast(ThemeContrast.ENHANCED)
            val selected = SettingsRepository(fixture.store).themedSettings.first()
            assertEquals(ThemePreferences(ThemeStyle.PLAIN_PAPER, ThemeContrast.ENHANCED), selected.theme)
            assertEquals(Appearance.CHALK, selected.settings.appearance)
            assertEquals("Reader", selected.settings.nickname)

            repository.setThemeStyle(ThemeStyle.KEYIN)
            val keyin = SettingsRepository(fixture.store).themedSettings.first()
            assertEquals(ThemePreferences(ThemeStyle.KEYIN, ThemeContrast.ENHANCED), keyin.theme)
            assertEquals(selected.settings, keyin.settings)

            for (style in listOf(ThemeStyle.VERMILION, ThemeStyle.INDIGO)) {
                repository.setThemeStyle(style)
                val recording = SettingsRepository(fixture.store).themedSettings.first()
                assertEquals(ThemePreferences(style, ThemeContrast.ENHANCED), recording.theme)
                assertEquals(selected.settings, recording.settings)
            }

            repository.setThemeStyle(ThemeStyle.DEFAULT)
            val restored = repository.themedSettings.first()
            assertEquals(ThemePreferences(ThemeStyle.DEFAULT, ThemeContrast.ENHANCED), restored.theme)
            assertEquals(selected.settings, restored.settings)
        }
    }

    @Test
    fun unknownStyleAndContrastFallBackWithoutDiscardingExistingValues() = runBlocking {
        IsolatedSettingsStore(ApplicationProvider.getApplicationContext<Context>()).use { fixture ->
            fixture.store.edit { values ->
                values[stringPreferencesKey("appearance")] = Appearance.PAPER.name
                values[stringPreferencesKey("theme_style")] = "future-style"
                values[stringPreferencesKey("theme_contrast")] = "future-contrast"
            }
            val restored = fixture.repository.themedSettings.first()
            assertEquals(ThemePreferences(), restored.theme)
            assertEquals(Appearance.PAPER, restored.settings.appearance)
        }
    }
}

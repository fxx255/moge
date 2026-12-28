package com.moge.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExportPaperPreferencesTest {
    @Test fun exportPaperSurvivesReopeningWithoutChangingTheAppsAppearance() = runBlocking {
        IsolatedSettingsStore(ApplicationProvider.getApplicationContext<Context>()).use { fixture ->
            val repo = fixture.repository
            assertEquals(ExportPaperPreferences(), repo.current().exportPaper)
            repo.setAppearance(Appearance.CHALK)
            for (style in ExportPaperTheme.entries) {
                val choice = ExportPaperPreferences(style, night = true)
                repo.setExportPaper(choice)
                val saved = SettingsRepository(fixture.store).current()
                assertEquals(choice, saved.exportPaper)
                assertEquals(Appearance.CHALK, saved.appearance)
            }
            fixture.store.edit { it[stringPreferencesKey("export_paper")] = "future-key" }
            assertEquals(ExportPaperTheme.FOLLOW_CURRENT, repo.current().exportPaper.theme)
        }
    }
}

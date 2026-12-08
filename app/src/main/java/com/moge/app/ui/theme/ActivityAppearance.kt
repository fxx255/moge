package com.moge.app.ui.theme

import android.graphics.Color
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moge.app.data.prefs.SettingsRepository
import com.moge.app.data.prefs.ThemePreferences
import com.moge.app.data.prefs.UserSettings

/** One saved snapshot drives both the first application frame and its system bars. */
internal fun ComponentActivity.setThemedContent(
    settings: SettingsRepository,
    content: @Composable () -> Unit,
) {
    val decor = window.decorView
    var ready = false
    decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            if (ready) decor.viewTreeObserver.removeOnPreDrawListener(this)
            return ready
        }
    })
    setContent {
        val snapshot by settings.themedSettings.collectAsStateWithLifecycle(initialValue = null)
        snapshot?.let { value ->
            WindowAppearance(value.settings, value.theme, onSystemBars = { dark ->
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }, content = content)
            SideEffect { ready = true }
        }
    }
}

@Composable
internal fun WindowAppearance(
    settings: UserSettings,
    preferences: ThemePreferences = ThemePreferences(),
    onSystemBars: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val dark = preferences.style.recordingThemeDark ?: usesChalk(settings.appearance, isSystemInDarkTheme())
    DisposableEffect(dark) {
        onSystemBars(dark)
        onDispose { }
    }
    CompositionLocalProvider(LocalThemePreferences provides preferences) {
        MogeTheme(appearance = settings.appearance, font = settings.font, language = settings.interfaceLanguage,
            bodyTextSizeSp = settings.bodyTextSizeSp, uiScalePercent = settings.uiScalePercent,
            listMarkers = settings.listMarkers, content = content)
    }
}

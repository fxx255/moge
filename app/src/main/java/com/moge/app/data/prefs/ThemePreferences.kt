package com.moge.app.data.prefs

internal enum class ThemeStyle(val preference: String) {
    DEFAULT("default"),
    PLAIN_PAPER("plain-paper"),
    FRAME("frame"),
    KEYIN("keyin"),
    VERMILION("vermilion"),
    INDIGO("indigo");

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.preference == value } ?: DEFAULT
    }
}

internal enum class ThemeContrast(val preference: String) {
    SYSTEM("system"),
    ENHANCED("more");

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.preference == value } ?: SYSTEM
    }
}

internal data class ThemePreferences(
    val style: ThemeStyle = ThemeStyle.DEFAULT,
    val contrast: ThemeContrast = ThemeContrast.SYSTEM,
)

internal data class ThemedSettings(val settings: UserSettings, val theme: ThemePreferences)

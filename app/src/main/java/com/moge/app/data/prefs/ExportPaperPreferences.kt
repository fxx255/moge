package com.moge.app.data.prefs

enum class ExportPaperTheme(val key: String) {
    FOLLOW_CURRENT("current"), CLASSIC_GRID("grid"), CLEAN_WHITE("white");

    companion object {
        fun fromPreference(key: String?) = entries.firstOrNull { it.key == key } ?: FOLLOW_CURRENT
    }
}

/** Night applies only to a themed sheet. Grids and print-friendly white are always light. */
data class ExportPaperPreferences(
    val theme: ExportPaperTheme = ExportPaperTheme.FOLLOW_CURRENT,
    val night: Boolean = false,
)

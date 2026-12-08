package com.moge.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.moge.app.R
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.ui.localization.rememberAppStrings

@Composable
internal fun ThemeStylePicker(value: ThemeStyle, onSelect: (ThemeStyle) -> Unit) {
    val strings = rememberAppStrings()
    var expanded by remember { mutableStateOf(false) }
    fun label(style: ThemeStyle) = strings.text(when (style) {
        ThemeStyle.DEFAULT -> R.string.theme_style_default
        ThemeStyle.PLAIN_PAPER -> R.string.theme_style_plain_paper
        ThemeStyle.FRAME -> R.string.theme_style_frame
        ThemeStyle.KEYIN -> R.string.theme_style_keyin
        ThemeStyle.VERMILION -> R.string.theme_style_vermilion
        ThemeStyle.INDIGO -> R.string.theme_style_indigo
    })
    PreferenceDropdown(strings.text(R.string.theme_style), label(value), expanded, "theme-style-dropdown",
        onExpandedChange = { expanded = it }) {
        ThemeStyle.entries.forEach { style ->
            PickerOption(label(style), style == value) {
                expanded = false
                onSelect(style)
            }
        }
    }
}

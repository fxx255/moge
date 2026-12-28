package com.moge.app.ui.export

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.moge.app.R
import com.moge.app.data.prefs.ExportPaperPreferences
import com.moge.app.data.prefs.ExportPaperTheme
import com.moge.app.ui.components.PaperModalSheet
import com.moge.app.ui.localization.rememberAppStrings

@Composable
internal fun ExportPaperSheet(
    busy: Boolean, onDismiss: () -> Unit, proofing: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val strings = rememberAppStrings()
    val density = LocalDensity.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val base = if (proofing) 268.dp else 540.dp
    val minimum = base * density.fontScale.coerceIn(1f, 2f)
    PaperModalSheet(
        strings.text(R.string.ui_share_images_2a61d),
        strings.text(if (busy) R.string.ui_cancel_close_2475f else R.string.ui_close_sharing_59808),
        onDismiss, Modifier.testTag("answer-export-dialog"),
    ) {
        // Avoid nesting the photo review's scroll container unless the controls
        // themselves won't fit alongside the header. Tiles always need finite bounds.
        if (windowHeight >= minimum + 136.dp) content()
        else Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).height(minimum),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
        )
    }
}

@Composable
internal fun ExportPaperPicker(
    paper: ExportPaperPreferences, hasWorld: Boolean, enabled: Boolean,
    onChange: (ExportPaperPreferences) -> Unit,
) {
    val strings = rememberAppStrings()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (theme in ExportPaperTheme.entries) {
            val label = when (theme) {
                ExportPaperTheme.FOLLOW_CURRENT -> R.string.export_follow_current
                ExportPaperTheme.CLASSIC_GRID -> R.string.export_classic_grid
                ExportPaperTheme.CLEAN_WHITE -> R.string.export_clean_white
            }
            FilterChip(selected = paper.theme == theme, onClick = { onChange(paper.copy(theme = theme)) },
                enabled = enabled, label = { Text(strings.text(label)) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("export-paper-${theme.key}"))
        }
        if (hasWorld && paper.theme == ExportPaperTheme.FOLLOW_CURRENT) {
            FilterChip(selected = paper.night, onClick = { onChange(paper.copy(night = !paper.night)) },
                enabled = enabled, label = { Text(strings.text(R.string.export_paper_night)) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("export-paper-night"))
        }
    }
}

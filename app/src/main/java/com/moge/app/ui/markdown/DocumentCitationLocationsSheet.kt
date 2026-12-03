package com.moge.app.ui.markdown

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.moge.app.R
import com.moge.app.ui.localization.rememberAppStrings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentCitationLocationsSheet(
    document: CitedDocument,
    lastLocation: String?,
    onSelect: (DocumentCitation) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = rememberAppStrings()
    val colors = MaterialTheme.colorScheme
    val pageNumbers = remember(document.citations) { document.citations.all { it.page != null } }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val grid = rememberLazyGridState()
    val locationFocus = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    var restoreLocationFocus by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (restoreLocationFocus && input.inputMode == InputMode.Keyboard &&
            grid.layoutInfo.visibleItemsInfo.any { it.key == lastLocation }) {
            locationFocus.requestFocus()
        }
        restoreLocationFocus = false
    }

    // Keep the sheet composed under the document Activity, including its lazy-grid position.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        sheetMaxWidth = 560.dp,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .testTag("citation-locations-sheet")) {
            val gap = 6.dp
            val minColumnWidth = (if (pageNumbers) 62.dp else 128.dp) * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns = ((maxWidth + gap) / (minColumnWidth + gap)).toInt().coerceIn(1, if (pageNumbers) 4 else 2)
            val maxTitleHeight = maxHeight * .24f
            val maxGridHeight = maxHeight * .67f
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            strings.text(if (pageNumbers) R.string.document_citation_pages else R.string.document_citation_locations),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            document.name,
                            Modifier.heightIn(max = maxTitleHeight).verticalScroll(rememberScrollState()),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, strings.text(R.string.document_citation_close))
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = grid,
                    modifier = Modifier.fillMaxWidth().heightIn(max = maxGridHeight).testTag("citation-locations-grid"),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items(document.citations, key = { it.locator }) { citation ->
                        val active = citation.locator == lastLocation
                        val label = citationLabel(citation.locator, strings)
                        val recent = strings.text(R.string.document_citation_recent)
                        Surface(
                            onClick = {
                                restoreLocationFocus = true
                                onSelect(citation)
                            },
                            modifier = Modifier
                                .then(if (active) Modifier.focusRequester(locationFocus) else Modifier)
                                .testTag("citation-location-${citation.locator}")
                                .semantics {
                                    role = Role.Button
                                    contentDescription = label
                                    selected = active
                                    if (active) stateDescription = recent
                                },
                            shape = MaterialTheme.shapes.small,
                            color = if (active) colors.primaryContainer else colors.surfaceContainerHigh,
                            contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
                            border = if (active) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outline),
                        ) {
                            Box(
                                Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (pageNumbers) citation.page.toString() else label,
                                    Modifier.clearAndSetSemantics {},
                                    style = MaterialTheme.typography.labelLarge,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

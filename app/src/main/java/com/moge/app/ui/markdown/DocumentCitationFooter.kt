package com.moge.app.ui.markdown

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.moge.app.R
import com.moge.app.core.TextResources
import com.moge.app.ui.document.DocumentPreviewActivity
import com.moge.app.ui.document.documentIcon
import com.moge.app.ui.localization.rememberAppStrings

@Composable
internal fun DocumentCitationFooter(documents: List<CitedDocument>) {
    if (documents.isEmpty()) return
    val strings = rememberAppStrings()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(strings.text(R.string.document_citations), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        documents.forEach { document ->
            if (document.citations.isNotEmpty()) key(document.id) { CitationFileCard(document) }
        }
    }
}

@Composable
private fun CitationFileCard(document: CitedDocument) {
    val strings = rememberAppStrings()
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val (icon, _) = documentIcon(document.name, strings)
    val onlyCitation = document.citations.singleOrNull()
    val focus = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    var sheetOpen by rememberSaveable(onlyCitation == null) { mutableStateOf(false) }
    var lastLocation by rememberSaveable { mutableStateOf<String?>(null) }
    var restoreCardFocus by remember { mutableStateOf(false) }
    LaunchedEffect(sheetOpen, restoreCardFocus) {
        if (!sheetOpen && restoreCardFocus) {
            if (input.inputMode == InputMode.Keyboard) focus.requestFocus()
            restoreCardFocus = false
        }
    }
    fun openCitation(citation: DocumentCitation) {
        DocumentPreviewActivity.openLink(context, citation.destination.toUri())
    }

    Surface(
        onClick = {
            if (onlyCitation == null) sheetOpen = true
            else openCitation(onlyCitation)
        },
        modifier = Modifier.fillMaxWidth().focusRequester(focus)
            .testTag("citation-file-${document.id}").semantics { role = Role.Button },
        color = colors.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            Modifier.heightIn(min = 62.dp).padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                modifier = Modifier.size(width = 34.dp, height = 36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(19.dp)) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(document.name, style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val count = strings.text(R.string.document_citation_count, document.citations.size)
                Text(
                    if (onlyCitation == null) count else "$count · ${citationLabel(onlyCitation.locator, strings)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp),
                tint = colors.onSurfaceVariant)
        }
    }
    if (sheetOpen) {
        DocumentCitationLocationsSheet(
            document,
            lastLocation,
            onSelect = { citation ->
                lastLocation = citation.locator
                openCitation(citation)
            },
            onDismiss = {
                restoreCardFocus = true
                sheetOpen = false
            },
        )
    }
}

internal fun citationLabel(locator: String, strings: TextResources): String {
    val number = locator.substringAfter(':').toIntOrNull()?.takeIf { it > 0 } ?: return locator
    val label = when (locator.substringBefore(':')) {
        "page" -> R.string.document_citation_page
        "section" -> R.string.document_citation_section
        "slide" -> R.string.document_citation_slide
        "sheet" -> R.string.document_citation_sheet
        "table" -> R.string.document_citation_table
        else -> return locator
    }
    return strings.text(label, number)
}

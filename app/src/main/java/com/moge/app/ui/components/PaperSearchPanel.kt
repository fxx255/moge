package com.moge.app.ui.components

import com.moge.app.R
import com.moge.app.ui.localization.rememberAppStrings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.PaperSearchStyle
import com.moge.app.ui.theme.KeyinStyle
import kotlinx.coroutines.launch

internal val PaperSearchPanelCornerRadius = PaperSearchStyle.panelCornerRadius

/** A single raised sheet holds the inset search field and borderless index filters. */
@Composable
internal fun PaperSearchPanel(
    query: String,
    onQuery: (String) -> Unit,
    hint: String,
    enabled: Boolean,
    filtersModifier: Modifier = Modifier,
    expandedContent: @Composable () -> Unit = {},
    scrollSway: () -> Float = { 0f },
    filters: @Composable RowScope.() -> Unit,
) {
    val strings = rememberAppStrings()
    val page = LocalPaperPageMotion.current
    val motion = MogeTheme.motionEnabled
    val editorial = MogeTheme.editorial
    val frame = MogeTheme.frame
    val keyin = MogeTheme.keyin
    val colors = MaterialTheme.colorScheme
    val enhanced = MogeTheme.enhancedContrast
    Surface(
        // Keep the top flush with the list viewport: a transparent top margin
        // exposes a thin strip of cards between the page header and this sheet.
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
            .graphicsLayer {
                if (motion) {
                    translationX = -PaperControlHorizontalTravel.toPx() * page.swipeDirection *
                        if (page.switching) paperControlSwipeFraction(page.swipeProgress()) else 0f
                    translationY = PaperControlVerticalTravel.toPx() * scrollSway()
                }
            }.testTag("paper-search-panel"),
        shape = RoundedCornerShape(PaperSearchPanelCornerRadius),
        color = if (editorial != null) Color.Transparent else MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (editorial == null) BorderStroke(PaperSearchStyle.panelBorderWidth,
            keyin?.seam ?: if (frame != null) colors.outline else colors.outlineVariant) else null,
        shadowElevation = when {
            frame != null || editorial != null || enhanced -> 0.dp
            keyin != null -> KeyinStyle.panelElevation
            else -> PaperSearchStyle.panelElevation
        },
    ) {
        Column(Modifier.padding(7.dp)) {
            TextField(
                value = query, onValueChange = onQuery, enabled = enabled, singleLine = true,
                placeholder = { Text(hint, maxLines = 1, style = MaterialTheme.typography.bodyMedium) },
                textStyle = MaterialTheme.typography.bodyMedium,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = if (query.isEmpty()) null else ({
                    IconButton(onClick = { onQuery("") }, enabled = enabled) {
                        Icon(Icons.Outlined.Close, strings.text(R.string.ui_clear_search_318ea))
                    }
                }),
                shape = RoundedCornerShape(PaperSearchStyle.fieldCornerRadius),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MogeTheme.paper.scratch,
                    unfocusedContainerColor = MogeTheme.paper.scratch,
                    disabledContainerColor = MogeTheme.paper.scratch,
                    focusedIndicatorColor = if (frame != null || keyin != null) colors.primary else Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().excludePageSwipe().semantics { contentDescription = hint }
                    .then(when {
                        editorial != null -> Modifier.editorialInset(editorial, PaperSearchStyle.fieldCornerRadius)
                        frame != null || keyin != null -> Modifier.border(PaperSearchStyle.panelBorderWidth, colors.outline,
                            RoundedCornerShape(PaperSearchStyle.fieldCornerRadius))
                        else -> Modifier
                    }),
            )
            Row(
                modifier = Modifier.fillMaxWidth().then(filtersModifier).excludePageSwipe()
                    .padding(top = 5.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                content = filters,
            )
            expandedContent()
        }
    }
}

@Composable
internal fun PaperCategoryFilter(selected: Boolean, onClick: () -> Unit, label: String, enabled: Boolean) {
    val visibility = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    FilterChip(
        selected = selected, onClick = {
            onClick()
            // Request the entire chip, including its padding, so a clipped edge
            // becomes visible with the smallest necessary horizontal scroll.
            scope.launch { visibility.bringIntoView() }
        }, label = { Text(label) }, enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp).bringIntoViewRequester(visibility),
        shape = RoundedCornerShape(PaperSearchStyle.filterCornerRadius), border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

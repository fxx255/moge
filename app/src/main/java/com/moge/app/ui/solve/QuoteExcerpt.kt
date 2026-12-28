package com.moge.app.ui.solve

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.moge.app.R
import com.moge.app.ui.localization.rememberAppStrings
import com.moge.app.ui.markdown.createMarkdownTextView
import com.moge.app.ui.markdown.renderMarkdownIfChanged
import com.moge.app.ui.theme.LocalAppTypeface
import com.moge.app.ui.theme.MogeTheme

@Composable
internal fun PendingQuote(excerpt: String, enabled: Boolean, onClear: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val strings = rememberAppStrings()
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag("pending-quote")
        .background(c.surfaceVariant, MaterialTheme.shapes.medium).padding(start = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        CompactQuote(excerpt, c.onSurfaceVariant,
            Modifier.weight(1f).quoteRule(c.primary).padding(vertical = 6.dp))
        IconButton(onClick = onClear, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(Icons.Outlined.Close, strings.text(R.string.ui_clear_quote), tint = c.onSurface)
        }
    }
}

@Composable
internal fun QuotedFollowUp(item: SolveItem.Question, enabled: Boolean, onEdit: (String) -> Unit) {
    val question = remember(item.text) { QuotedQuestion.fromMessage(item.text) }
    val ink = MogeTheme.paper.onStickyNote
    val quote = question.excerpt
    if (quote != null) {
        val strings = rememberAppStrings()
        var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
        val label = strings.text(if (expanded) R.string.ui_fold_quote else R.string.ui_expand_quote)
        Box(Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag("history-quote").heightIn(min = 48.dp)
            .background(ink.copy(alpha = .07f), MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClickLabel = label) { expanded = !expanded }
            .padding(10.dp).quoteRule(ink), contentAlignment = Alignment.CenterStart) {
            if (expanded) UserQuestionText(quote, color = ink, showSourceCopy = false, tapLabel = label) {
                expanded = false
            } else CompactQuote(quote, ink)
        }
    }
    if (quote == null || question.text.isNotEmpty()) {
        UserQuestionText(question.text, color = ink, showSourceCopy = false,
            onClick = if (enabled) ({ onEdit(item.id) }) else null)
    }
}

/** Keep editable LaTeX in the draft, but show real inline math in the two-line preview.
 * A cutoff through a formula falls back to plain text, never a partial TeX parse. */
@Composable
private fun CompactQuote(excerpt: String, color: Color, modifier: Modifier = Modifier) {
    val preview = remember(excerpt) { quotePreview(excerpt) }
    val math = remember(preview) { userMathSource(preview)?.takeUnless { it.incomplete } }
    val style = MaterialTheme.typography.bodySmall
    if (math == null) {
        Text(preview, modifier, color = color, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
        return
    }
    val ink = color.toArgb()
    val face = LocalAppTypeface.current
    val locale = LocalConfiguration.current.locales.toLanguageTags()
    val size = with(LocalDensity.current) { style.fontSize.toPx() }
    val limit = with(LocalDensity.current) { style.lineHeight.toDp() * 3 }
    BoxWithConstraints(modifier.fillMaxWidth().heightIn(max = limit).clipToBounds()) {
        val width = constraints.maxWidth
        key(ink, size, face, locale) {
            AndroidView(modifier = Modifier.fillMaxWidth().testTag("quote-formula"), factory = { context ->
                createMarkdownTextView(context, ink, ink, selectable = false, fontSizePx = size, bodyTypeface = face)
                    .apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
            }, update = {
                it.contentDescription = preview
                renderMarkdownIfChanged(it, math.renderSource, width, ink, ink)
            })
        }
    }
}

private fun Modifier.quoteRule(color: Color) = drawBehind {
    val inset = 2.dp.toPx()
    drawLine(color, Offset(inset, inset), Offset(inset, size.height - inset), 3.dp.toPx(), StrokeCap.Round)
}.padding(start = 12.dp)

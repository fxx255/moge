package com.moge.app.ui.markdown

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.moge.app.data.parse.LiveFigureDraft
import com.moge.app.ui.figure.LiveFigureCanvas
import com.moge.app.ui.figure.rememberLiveFigure
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moge.app.R
import com.moge.app.ui.localization.rememberAppStrings
import com.moge.app.ui.theme.MogeTheme

/** A figure keeps its identity while its protocol anchor becomes a generated image. */
@Composable
internal fun StreamingFigureSlot(index: Int, path: String?, pending: Boolean,
    modifier: Modifier = Modifier, draft: LiveFigureDraft? = null, onClick: () -> Unit) {
    val strings = rememberAppStrings()
    val motion = MogeTheme.motionEnabled && !MogeTheme.enhancedContrast
    var displayed by remember(path) { mutableStateOf(false) }
    val live = rememberLiveFigure(draft, hasPng = !displayed && !path.isNullOrBlank())
    Column(modifier.fillMaxWidth().testTag("figure-slot-$index")
        .animateContentSize(tween(if (motion) 180 else 0))) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val placeholderHeight = maxWidth * FIGURE_PLACEHOLDER_HEIGHT_RATIO
        when {
            !path.isNullOrBlank() -> InlineFigure(path, onClick, index + 1, placeholderHeight = placeholderHeight,
                handoff = live, onDisplayed = { displayed = true })
            draft != null && live != null -> {
                val label = strings.text(R.string.ui_figure_1_s_a25b7, index + 1)
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    LiveFigureCanvas(live, label)
                    FigureCaption(label)
                }
            }
            pending -> {
                val label = strings.text(R.string.ui_figure_generating)
                Column(Modifier.fillMaxWidth().height(placeholderHeight).clip(MaterialTheme.shapes.small)
                    .background(MogeTheme.paper.scratch).testTag("figure-pending-$index")
                    .semantics { contentDescription = label },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
                    if (motion) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    else CircularProgressIndicator(progress = { .65f }, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            else -> FailedFigureHint(index)
        }
    }
    }
}

/** 未知几何尺寸的生成图使用与常用曲线图相同的高宽比，随回答栏宽度变化。 */
private const val FIGURE_PLACEHOLDER_HEIGHT_RATIO = 0.66f

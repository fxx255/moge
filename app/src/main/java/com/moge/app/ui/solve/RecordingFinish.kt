package com.moge.app.ui.solve

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.ui.theme.ConversationComposerStyle
import com.moge.app.ui.theme.LocalThemePreferences

internal enum class RecordingFinish { PRINT, CONSOLE }

@Composable
internal fun recordingFinish(newConversation: Boolean): RecordingFinish? =
    if (!newConversation) null else when (LocalThemePreferences.current.style) {
        ThemeStyle.VERMILION -> RecordingFinish.PRINT
        ThemeStyle.INDIGO -> RecordingFinish.CONSOLE
        else -> null
    }

@Composable
internal fun Modifier.recordingHeaderFinish(finish: RecordingFinish?): Modifier {
    if (finish == null) return this
    val colors = MaterialTheme.colorScheme
    return drawBehind {
        val edge = 16.dp.toPx()
        val end = size.width - edge
        if (end - edge < 72.dp.toPx()) return@drawBehind
        val baseline = size.height - 1.dp.toPx()
        val stroke = 1.dp.toPx()
        when (finish) {
            RecordingFinish.PRINT -> {
                val upper = baseline - 3.dp.toPx()
                drawLine(colors.outlineVariant, Offset(edge, upper), Offset(end, upper), stroke)
                drawLine(colors.outline, Offset(edge, baseline), Offset(end, baseline), stroke)
                for (x in listOf(edge, end)) {
                    drawLine(colors.outline, Offset(x, upper - 3.dp.toPx()), Offset(x, baseline), stroke)
                }
            }
            RecordingFinish.CONSOLE -> {
                val terminal = end - 26.dp.toPx()
                drawLine(colors.outline, Offset(edge, baseline), Offset(terminal - 8.dp.toPx(), baseline), stroke)
                drawLine(colors.primary, Offset(terminal, baseline), Offset(end - 8.dp.toPx(), baseline), stroke)
                drawLine(colors.outline, Offset(end - 4.dp.toPx(), baseline), Offset(end, baseline), stroke)
            }
        }
    }
}

/** The marks fit in the title's existing clearance and never participate in text measurement. */
@Composable
internal fun Modifier.recordingTitleFinish(finish: RecordingFinish?): Modifier {
    if (finish == null) return this
    val colors = MaterialTheme.colorScheme
    return drawBehind {
        if (size.width < 45.dp.toPx()) return@drawBehind
        val start = 2.dp.toPx()
        val y = size.height - 4.dp.toPx()
        val stroke = 1.dp.toPx()
        when (finish) {
            RecordingFinish.PRINT -> {
                val end = start + 22.dp.toPx()
                drawLine(colors.primary, Offset(start, y), Offset(end, y), stroke)
                drawLine(colors.primary, Offset(start, y - 4.dp.toPx()), Offset(start, y), stroke)
                drawLine(colors.primary, Offset(end - 2.dp.toPx(), y - 4.dp.toPx()), Offset(end, y), stroke)
            }
            RecordingFinish.CONSOLE -> {
                val short = 6.dp.toPx()
                val gap = 4.dp.toPx()
                drawLine(colors.primary, Offset(start, y), Offset(start + short, y), stroke)
                drawLine(colors.outline, Offset(start + short + gap, y), Offset(start + 34.dp.toPx(), y), stroke)
            }
        }
    }
}

/** All finish marks are painted inside the original rounded composer surface. */
@Composable
internal fun Modifier.recordingComposerFinish(finish: RecordingFinish?): Modifier {
    if (finish == null) return this
    val colors = MaterialTheme.colorScheme
    return drawBehind {
        val edge = 4.dp.toPx()
        val inset = Size(size.width - 2 * edge, size.height - 2 * edge)
        if (inset.width < 56.dp.toPx() || inset.height <= 0f) return@drawBehind
        val stroke = 1.dp.toPx()
        when (finish) {
            RecordingFinish.PRINT -> {
                val start = ConversationComposerStyle.cornerRadius.toPx()
                val end = size.width - start
                if (end - start < 28.dp.toPx()) return@drawBehind
                val y = size.height - edge
                drawLine(colors.outlineVariant, Offset(start, y), Offset(end, y), stroke)
                drawLine(colors.primary, Offset(start, y), Offset(start + 19.dp.toPx(), y), stroke)
            }
            RecordingFinish.CONSOLE -> {
                val radius = (ConversationComposerStyle.cornerRadius.toPx() - edge).coerceAtLeast(0f)
                drawRoundRect(colors.outlineVariant, Offset(edge, edge), inset, CornerRadius(radius),
                    style = Stroke(stroke))
                val rail = (inset.width * .21f).coerceAtMost(104.dp.toPx())
                val gap = 5.dp.toPx()
                drawLine(colors.outline, Offset(center.x - rail, edge), Offset(center.x - gap, edge), stroke)
                drawLine(colors.primary, Offset(center.x + gap, edge), Offset(center.x + rail, edge), stroke)
            }
        }
    }
}

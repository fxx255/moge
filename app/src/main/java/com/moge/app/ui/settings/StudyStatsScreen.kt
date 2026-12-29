package com.moge.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moge.app.R
import com.moge.app.data.db.ModelStudyStats
import com.moge.app.data.db.StudyPeriod
import com.moge.app.data.db.StudyStats
import com.moge.app.data.db.UsageCount
import com.moge.app.ui.components.PaperHeaderStyle
import com.moge.app.ui.components.PaperScaffold
import com.moge.app.ui.components.worldSection
import com.moge.app.ui.localization.rememberAppStrings
import com.moge.app.ui.theme.MogeTheme
import java.text.NumberFormat

@Composable
internal fun StudyStatsScreen(onBack: () -> Unit, vm: StudyStatsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    StudyStatsPage(state, onBack, vm::select, vm::retry)
}

@Composable
internal fun StudyStatsPage(
    state: StudyStatsState, onBack: () -> Unit, onSelect: (StudyPeriod) -> Unit, retry: () -> Unit,
) {
    val strings = rememberAppStrings()
    val scheme = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val counts = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val decimal = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 } }
    PaperScaffold(title = strings.text(R.string.study_stats_title), onBack = onBack,
        headerStyle = PaperHeaderStyle.Single) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (period in StudyPeriod.entries) {
                    val label = when (period) {
                        StudyPeriod.WEEK -> R.string.study_week
                        StudyPeriod.MONTH -> R.string.study_month
                        StudyPeriod.ALL -> R.string.study_all
                    }
                    FilterChip(selected = state.period == period, onClick = { onSelect(period) },
                        label = { Text(strings.text(label)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            val stats = state.stats
            when {
                state.failed -> {
                    StatusText(strings.text(R.string.study_failed))
                    TextButton(onClick = retry) { Text(strings.text(R.string.study_retry)) }
                }
                stats == null -> if (MogeTheme.decorativeMotion) CircularProgressIndicator(Modifier.padding(20.dp))
                    else StatusText(strings.text(R.string.study_loading))
                stats.empty -> StatusText(strings.text(R.string.study_empty))
                else -> key(state.period) {
                    LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxWidth().testTag("study-stats"),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item("summary") { StudyOverview(stats, counts) }
                        if (stats.categories.isNotEmpty()) item("subjects") { Subjects(stats, counts) }
                        if (stats.models.isNotEmpty()) {
                            item("usage") {
                                Text(strings.text(R.string.study_model_title), style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(horizontal = 4.dp))
                            }
                            items(stats.models, key = { "model:" + it.label }) { model ->
                                ModelUsageCard(model, counts, decimal)
                            }
                        }
                        item("basis") {
                            Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val limited = stats.models.any { model ->
                                    model.input.partial || model.output.partial || model.calls.partial ||
                                        model.averageAnswerMs == null || model.tokensPerSecond == null
                                }
                                if (limited) Text(strings.text(R.string.study_limited),
                                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                Text(strings.text(R.string.study_basis), style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyOverview(stats: StudyStats, counts: NumberFormat) {
    Column(Modifier.fillMaxWidth().worldSection().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Measure(R.string.study_solved, counts.format(stats.solved), large = true)
            Measure(R.string.study_chats, counts.format(stats.chats), large = true)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Measure(R.string.study_streak, counts.format(stats.streakDays))
            Measure(R.string.study_active, counts.format(stats.activeDays))
        }
    }
}

@Composable
private fun RowScope.Measure(title: Int, value: String, large: Boolean = false) {
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(rememberAppStrings().text(title), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
            style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Subjects(stats: StudyStats, counts: NumberFormat) {
    val strings = rememberAppStrings()
    val scheme = MaterialTheme.colorScheme
    val total = (stats.solved + stats.chats).coerceAtLeast(1)
    SettingsSection(strings.text(R.string.study_subjects)) {
        stats.categories.forEachIndexed { index, category ->
            val ratio = (category.count.toFloat() / total).coerceIn(0f, 1f)
            val color = if (index % 2 == 0) scheme.primary else scheme.secondary
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)
                .semantics(mergeDescendants = true) {
                    progressBarRangeInfo = ProgressBarRangeInfo(ratio, 0f..1f)
                }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(category.name ?: strings.text(R.string.study_uncategorized),
                        Modifier.weight(1f).padding(end = 10.dp), style = MaterialTheme.typography.bodyMedium)
                    Text(counts.format(category.count), style = MaterialTheme.typography.labelLarge, color = color)
                }
                Box(Modifier.fillMaxWidth().height(6.dp).background(scheme.surfaceVariant, CircleShape)) {
                    Spacer(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(color, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun ModelUsageCard(model: ModelStudyStats, counts: NumberFormat, decimal: NumberFormat) {
    val strings = rememberAppStrings()
    fun format(count: UsageCount) = count.value?.let { (if (count.partial) "≥" else "") + counts.format(it) } ?: "—"
    fun fraction(value: Double) = if (value > 0 && value < .1) "<0.1" else decimal.format(value)
    Column(Modifier.fillMaxWidth().worldSection().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(model.label.ifBlank { strings.text(R.string.study_unknown_model) },
                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(strings.text(R.string.study_calls, format(model.calls)),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Measure(R.string.study_input, format(model.input))
            Measure(R.string.study_output, format(model.output))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Measure(R.string.study_latency, model.averageAnswerMs?.let {
                strings.text(R.string.study_seconds, fraction(it / 1000))
            } ?: "—")
            Measure(R.string.study_rate, model.tokensPerSecond?.let {
                strings.text(R.string.ui_usage_average_output_speed, fraction(it))
            } ?: "—")
        }
    }
}

package com.moge.app.ui.viewer

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.moge.app.R
import com.moge.app.data.parse.FigureFields
import com.moge.app.data.parse.FigureSpecEditor
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.ui.localization.rememberAppStrings
import com.moge.app.ui.theme.MonoFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun FigureActions(
    dark: Boolean, enabled: Boolean, onPaper: (Boolean) -> Unit, onEdit: () -> Unit, onSave: () -> Unit,
) {
    val strings = rememberAppStrings()
    Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier
        .navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)
        .widthIn(max = 620.dp).fillMaxWidth()) {
        BoxWithConstraints(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            val scaledWidth = maxWidth / LocalDensity.current.fontScale
            val singleRow = scaledWidth >= 462.dp
            val compact = scaledWidth < 314.dp
            val inset = if (compact) PaddingValues(horizontal = 10.dp, vertical = 10.dp) else ButtonDefaults.ContentPadding
            val paper: @Composable () -> Unit = {
                for (blackboard in listOf(false, true)) {
                    FilterChip(selected = dark == blackboard, onClick = { onPaper(blackboard) }, enabled = enabled,
                        label = { Text(strings.text(if (blackboard) R.string.figure_dark else R.string.figure_light)) },
                        modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            val tools: @Composable () -> Unit = {
                OutlinedButton(onEdit, enabled = enabled, contentPadding = inset) {
                    if (!compact) {
                        Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(strings.text(R.string.figure_edit))
                }
                Button(onSave, enabled = enabled, contentPadding = inset) {
                    if (!compact) {
                        Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(strings.text(R.string.figure_save_png))
                }
            }
            Column {
                val spacing = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = spacing, verticalAlignment = Alignment.CenterVertically) {
                    paper()
                    if (singleRow) tools()
                }
                if (!singleRow) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = spacing) { tools() }
            }
        }
    }
}

/** The dirty draft lives only in this dialog. Mode switches validate the visible fields
 * and carry all the other spec properties forward. Only Apply can replace the reference. */
@Composable
internal fun FigureEditorDialog(
    original: ReplyFigure,
    onClose: () -> Unit,
    onApply: suspend (ReplyFigure) -> Unit,
) {
    val strings = rememberAppStrings()
    val scope = rememberCoroutineScope()
    var working by remember(original) { mutableStateOf(original) }
    var fields by remember(original) { mutableStateOf(FigureFields.from(original)) }
    var raw by remember(original) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun reset() {
        working = original
        fields = FigureFields.from(original)
        raw = null
        error = null
    }

    fun commit(switchMode: Boolean) {
        if (busy) return
        val source = raw
        val current = working
        val quick = fields
        busy = true
        error = null
        scope.launch {
            var valid = false
            try {
                val edited = withContext(Dispatchers.Default) {
                    if (source == null) FigureSpecEditor.quick(current, quick)
                    else FigureSpecEditor.parse(original, source)
                }
                valid = true
                if (switchMode) {
                    val json = if (source == null) withContext(Dispatchers.Default) {
                        FigureSpecEditor.source(edited)
                    } else null
                    fields = FigureFields.from(edited)
                    working = edited
                    raw = json
                } else onApply(edited)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = when {
                    valid -> R.string.figure_error
                    source != null -> R.string.figure_bad_spec
                    (current as? ReplyFigure.Plot)?.spec?.timing != null -> R.string.figure_bad_step
                    (current as? ReplyFigure.Plot)?.spec?.bode != null -> R.string.figure_bad_bode
                    !FigureSpecEditor.supportsRanges(current) -> R.string.figure_bad_title
                    else -> R.string.figure_bad_range
                }
            } finally { busy = false }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.safeDrawingPadding().imePadding().padding(12.dp)
            .widthIn(max = 580.dp).fillMaxWidth().testTag("figure-editor"),
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
            EditorBody(error) { fieldsModifier ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(strings.text(R.string.figure_edit_title), Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onClose, enabled = !busy) {
                        Icon(Icons.Filled.Close, strings.text(R.string.ui_close_6c14b))
                    }
                }
                Column(fieldsModifier,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(raw == null, { if (raw != null) commit(true) },
                            { Text(strings.text(R.string.figure_basic)) }, enabled = !busy)
                        FilterChip(raw != null, { if (raw == null) commit(true) }, { Text("JSON") }, enabled = !busy)
                        TextButton(onClick = ::reset, enabled = !busy) { Text(strings.text(R.string.figure_reset)) }
                    }
                    if (raw == null) {
                        BasicFigureFields(fields, working, !busy) {
                            fields = it
                            error = null
                        }
                    } else {
                        OutlinedTextField(value = raw.orEmpty(), onValueChange = { raw = it; error = null },
                            label = { Text(strings.text(R.string.figure_raw)) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth().testTag("figure-json"),
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                            minLines = 5, maxLines = 14)
                    }
                    Spacer(Modifier.height(2.dp))
                }
                error?.let {
                    Text(strings.text(it), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        .heightIn(max = 90.dp).verticalScroll(rememberScrollState()),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = { commit(false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(strings.text(if (busy) R.string.figure_redrawing else R.string.figure_apply))
                }
            }
        }
    }
}

/** Normally keep the close and apply buttons pinned. In landscape the IME may
 * leave less height than those controls alone; then let the whole sheet scroll. */
@Composable
private fun EditorBody(error: Int?, content: @Composable (Modifier) -> Unit) {
    BoxWithConstraints {
        val short = maxHeight / LocalDensity.current.fontScale < 250.dp
        val outer = rememberScrollState()
        val inner = rememberScrollState()
        LaunchedEffect(short, error) {
            if (short && error != null) outer.scrollTo(outer.maxValue)
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
            .then(if (short) Modifier.verticalScroll(outer) else Modifier)) {
            content(if (short) Modifier else Modifier.weight(1f, fill = false).verticalScroll(inner))
        }
    }
}

@Composable
private fun BasicFigureFields(
    value: FigureFields, working: ReplyFigure, enabled: Boolean, onChange: (FigureFields) -> Unit,
) {
    val strings = rememberAppStrings()
    OutlinedTextField(value.title, { onChange(value.copy(title = it)) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("figure-title"), enabled = enabled,
        label = { Text(strings.text(R.string.figure_title)) })
    val plot = (working as? ReplyFigure.Plot)?.spec
    plot?.timing?.let { timing ->
        OutlinedTextField(value.timeStep, { onChange(value.copy(timeStep = it)) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("figure-step"), enabled = enabled,
            label = { Text("Δt (" + timing.unit + ")") })
    }
    if (!FigureSpecEditor.supportsRanges(working)) return
    for (axis in listOf("x", "y")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val x = axis == "x"
            val unit = plot?.bode?.let { if (x) " (" + it.unit + ")" else " (dB)" }.orEmpty()
            OutlinedTextField(if (x) value.xMin else value.yMin,
                { onChange(if (x) value.copy(xMin = it) else value.copy(yMin = it)) },
                Modifier.weight(1f).testTag(axis + "Min"), singleLine = true, enabled = enabled,
                label = { Text(axis + "Min" + unit) }, placeholder = { Text(strings.text(R.string.figure_auto)) })
            OutlinedTextField(if (x) value.xMax else value.yMax,
                { onChange(if (x) value.copy(xMax = it) else value.copy(yMax = it)) },
                Modifier.weight(1f).testTag(axis + "Max"), singleLine = true, enabled = enabled,
                label = { Text(axis + "Max" + unit) }, placeholder = { Text(strings.text(R.string.figure_auto)) })
        }
    }
}

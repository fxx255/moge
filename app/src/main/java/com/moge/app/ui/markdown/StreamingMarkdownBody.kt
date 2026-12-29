package com.moge.app.ui.markdown

import com.moge.app.ui.theme.markdownMarkerAccent
import com.moge.app.ui.theme.markdownSelectionAlpha

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.SpannedString
import android.util.Log
import android.widget.TextView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.moge.app.R
import com.moge.app.data.parse.LiveFigureDraft
import com.moge.app.ui.theme.LocalAppTypeface
import com.moge.app.ui.theme.LocalBodyTextSize
import com.moge.app.ui.theme.MogeTheme
import io.noties.markwon.Markwon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** One reading tree survives receive, completion and interruption. Only safe ink is exposed. */
@Composable
internal fun StreamingMarkdownBody(
    content: String,
    streaming: Boolean = true,
    imagePaths: List<String> = emptyList(),
    appendUnreferencedImages: Boolean = true,
    liveFigures: Map<Int, LiveFigureDraft> = emptyMap(),
    onImageClick: (List<String>, Int) -> Unit = { _, _ -> },
) {
    val tokenizer = remember { StreamingMarkdownTokenizer() }
    val latestContent = rememberUpdatedState(content)
    var snapshot by remember { mutableStateOf(tokenizer.document(content, flush = !streaming)) }
    var renderedContent by remember { mutableStateOf(content) }
    var hasStreamed by remember { mutableStateOf(streaming) }
    if (streaming) SideEffect { hasStreamed = true }
    LaunchedEffect(tokenizer, streaming, if (streaming) null else content) {
        if (!streaming) {
            snapshot = tokenizer.document(latestContent.value, flush = true)
            renderedContent = latestContent.value
        } else while (isActive) {
            val next = latestContent.value
            if (next != renderedContent) {
                snapshot = tokenizer.document(next)
                renderedContent = next
            }
            delay(80)
        }
    }
    val motion = MogeTheme.decorativeMotion
    val animate = hasStreamed && motion
    val visiblePaths = remember(imagePaths) { imagePaths.filter(String::isNotBlank) }
    // Keep consecutive paragraphs in one native view so selection can continue
    // across them. Only actual tables and figures divide the reading surface.
    val displayed = remember(renderedContent, snapshot.visibleEnd) {
        renderedContent.take(snapshot.visibleEnd.coerceIn(0, renderedContent.length)).trimEnd('\r', '\n')
    }
    val answer = remember(displayed, streaming) {
        if (streaming) AnswerCitations(displayed) else splitAnswerCitations(displayed)
    }
    val seen = remember(answer.body) { mutableSetOf<String>() }
    val segments = remember(answer.body) { splitFigureSegments(answer.body, 512, seen) }
    // Tool calls arrive before the model writes any anchors. Use the same slot keys
    // before, during and after anchoring so moving a figure never replays its strokes.
    val order = remember(segments, liveFigures.keys, streaming, imagePaths.size, appendUnreferencedImages) {
        if (!appendUnreferencedImages) segments else {
            val ids = if (streaming) liveFigures.keys.sorted() else (1..imagePaths.size).toList()
            segments + ids.filter { it.toString() !in seen }.map { FigureSegment("", it - 1) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            order.forEachIndexed { index, segment ->
                if (segment.figureIndex != null) {
                    val figure = segment.figureIndex
                    key("figure-$figure") {
                        val path = imagePaths.getOrNull(figure)
                        StreamingFigureSlot(figure, path, streaming, draft = liveFigures[figure + 1],
                            modifier = markdownReadingBlockModifier("figure:$figure")) {
                            val visibleIndex = imagePaths.take(figure).count(String::isNotBlank)
                            onImageClick(visiblePaths, visibleIndex)
                        }
                    }
                } else if (segment.text.isNotBlank()) {
                    key("ink-$index") {
                        val chunks = remember(segment.text) { splitMarkdownTableBlocks(segment.text) }
                        chunks.forEachIndexed { chunkIndex, chunk -> key(chunkIndex) {
                            if (chunk.isTable) MarkdownTableBlock(chunk.text, animateRows = animate,
                                catchingUp = !streaming, modifier = markdownReadingBlockModifier(chunk.text))
                            else {
                                val raw = if (chunk.text == renderedContent) snapshot else {
                                    val chunkTokenizer = remember { StreamingMarkdownTokenizer() }
                                    remember(chunk.text) { chunkTokenizer.document(chunk.text) }
                                }
                                val whole = !streaming || index < segments.lastIndex || chunkIndex < chunks.lastIndex
                                val ink = remember(raw, whole) { raw.copy(visibleEnd = chunk.text.length,
                                    renderedPrefixEnd = if (whole) chunk.text.length else raw.renderedPrefixEnd) }
                                StreamingMarkdownChunk(ink, animate, catchingUp = !streaming)
                            }
                        } }
                    }
                }
            }
        DocumentCitationFooter(answer.documents)
    }
}

private data class StreamingMarkdownRenderCache(
    val tailId: Long, val prefix: String, val visibleTail: String, val widthPx: Int,
    val textColor: Int, val linkColor: Int, val renderedPrefix: Spanned,
)

@Composable
internal fun StreamingMarkdownChunk(snapshot: StreamingMarkdownSnapshot, animate: Boolean = false, catchingUp: Boolean = false) {
    val readingBlock = rememberReadingBlock()
    val selectionScrollHost = LocalSelectionScrollHost.current
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val linkColor = MaterialTheme.colorScheme.primary.toArgb()
    val markerColor = markdownMarkerAccent()
    val selectionAlpha = markdownSelectionAlpha()
    val listMarkers = com.moge.app.ui.theme.LocalListMarkerSettings.current
    val surface = MaterialTheme.colorScheme.surface.toArgb()
    val typeface = LocalAppTypeface.current
    val locale = LocalConfiguration.current.locales.toLanguageTags()
    val bodyTextSize = LocalBodyTextSize.current
    val fontSize = with(LocalDensity.current) { bodyTextSize.toPx() }
    val host = LocalReadingScrollHost.current
    val reveal = remember(host, readingBlock) { StreamingInkReveal(host, readingBlock) }
    reveal.enabled = animate
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        key(typeface, locale, textColor, linkColor, markerColor, listMarkers, surface, selectionAlpha, fontSize, selectionScrollHost) {
            // Prepared ink is installed on a native TextView and starts a platform animator.
            val scope = rememberCoroutineScope { Dispatchers.Main.immediate }
            val preparation = remember(scope) { StreamingPrefixPreparation(scope) }
            DisposableEffect(preparation) { onDispose { preparation.clear() } }
            AndroidView(modifier = Modifier.fillMaxWidth().clipToBounds()
                .onGloballyPositioned { readingBlock?.coordinates = it }, factory = { context ->
                createMarkdownTextView(context, textColor, linkColor, markerColor = markerColor, fontSizePx = fontSize, listMarkers = listMarkers,
                    selectionScrollHost = selectionScrollHost, selectionSurfaceColor = surface, selectionAlpha = selectionAlpha,
                    bodyTypeface = typeface, inkReveal = reveal, incrementalUpdates = true).also {
                    it.setSpannableFactory(StreamingTextBufferFactory)
                    readingBlock?.view = it
                }
            }, update = {
                readingBlock?.view = it
                val view = it
                val end = (snapshot.renderedPrefixEnd - snapshot.tailStart).coerceIn(0, snapshot.tail.length)
                val cache = view.getTag(R.id.streaming_markdown_cache) as? StreamingMarkdownRenderCache
                fun display(prepared: String?) {
                    renderStreamingMarkdown(view, snapshot, width, textColor, linkColor, prepared)
                    reveal.update(view, catchingUp)
                }
                // Literal appends already use DynamicLayout directly. Only move expensive
                // normalization and formula measurement off the gesture thread when needed.
                if (!catchingUp && width > 0 && end >= 1024 && cache != null &&
                    snapshot.tail.startsWith(cache.visibleTail) &&
                    !(cache.prefix.length == end && snapshot.tail.startsWith(cache.prefix))) {
                    preparation.submit(snapshot.tail.substring(0, end), snapshot.tail,
                        formulaMaxWidthPx(view, width), view.textSize, ::display)
                } else {
                    preparation.clear()
                    display(null)
                }
            })
        }
    }
}

/** Cache closed syntax, append only safe literal prose, and premeasure new formula ink. */
internal fun renderStreamingMarkdown(view: TextView, snapshot: StreamingMarkdownSnapshot,
    widthPx: Int, textColor: Int, linkColor: Int, preparedPrefix: String? = null) {
    val tail = snapshot.tail.take((snapshot.visibleEnd - snapshot.tailStart).coerceIn(0, snapshot.tail.length))
    rememberMarkdownRenderSource(view, tail, widthPx)
    if (view.currentTextColor != textColor) view.setTextColor(textColor)
    if (view.linkTextColors?.defaultColor != linkColor) view.setLinkTextColor(linkColor)
    val prefixLength = (snapshot.renderedPrefixEnd - snapshot.tailStart).coerceIn(0, tail.length)
    if (widthPx <= 0) {
        if (view.text.toString() != tail) view.text = tail
        view.setTag(R.id.streaming_markdown_cache, null)
        return
    }
    val source = tail.substring(0, prefixLength)
    val previous = (view.getTag(R.id.streaming_markdown_cache) as? StreamingMarkdownRenderCache)?.takeIf {
        it.widthPx == widthPx && it.textColor == textColor && it.linkColor == linkColor
    }
    val cached = previous?.takeIf {
        it.tailId == snapshot.tailId && it.prefix == source && it.widthPx == widthPx &&
            it.textColor == textColor && it.linkColor == linkColor
    }
    // AndroidView can update again for the same safe ink (including an unfinished
    // formula arriving). Avoid copying every span just to discover that it is unchanged.
    if (cached?.visibleTail == tail) return
    val buffer = view.text as? SpannableStringBuilder
    if (cached != null && buffer != null && tail.startsWith(cached.visibleTail)) {
        // Closed syntax and its spans have not changed. DynamicLayout updates only
        // the affected paragraph; selection and the existing formula ink survive.
        buffer.append(tail.substring(cached.visibleTail.length))
        view.setTag(R.id.streaming_markdown_cache, cached.copy(visibleTail = tail))
        return
    }
    if (prefixLength == 0) {
        if (view.text.toString() != tail) view.text = tail
        view.setTag(R.id.streaming_markdown_cache,
            StreamingMarkdownRenderCache(snapshot.tailId, source, tail, widthPx, textColor, linkColor, SpannedString("")))
        return
    }
    val prefix = cached?.renderedPrefix ?: runCatching {
        val prepared = preparedPrefix ?: prepareStreamingPrefix(source, formulaMaxWidthPx(view, widthPx), view.textSize)
        val parsed = (view.tag as Markwon).toMarkdown(prepared)
        val resolved = if (previous != null && source.startsWith(previous.prefix))
            reuseReadyLatex(parsed, previous.renderedPrefix) else parsed
        readyLatex(view, resolved, widthPx, textColor, tail)
        // Markwon removes trailing block whitespace. The still-growing literal
        // suffix needs those paragraph separators before its first character.
        val whitespace = source.takeLastWhile(Char::isWhitespace)
        val retained = resolved.toString().takeLastWhile(Char::isWhitespace)
        if (whitespace.endsWith(retained)) SpannableStringBuilder(resolved)
            .append(whitespace.dropLast(retained.length)) else resolved
    }.onFailure {
        Log.e(RENDER_LOG_TAG, "buffered markdown render failed", it)
        appendRenderErrorLog(view.context, tail, it)
    }.getOrNull()
    if (prefix == null) { view.text = tail; return }
    val combined = SpannableStringBuilder(prefix).append(tail.substring(prefixLength))
    runCatching {
        (view.tag as Markwon).setParsedMarkdown(view, combined)
        view.scrollTo(0, 0)
        view.setTag(R.id.streaming_markdown_cache,
            StreamingMarkdownRenderCache(snapshot.tailId, source, tail, widthPx, textColor, linkColor, prefix))
    }.onFailure {
        Log.e(RENDER_LOG_TAG, "buffered markdown display failed", it)
        appendRenderErrorLog(view.context, tail, it)
        view.text = tail
        view.setTag(R.id.streaming_markdown_cache, null)
    }
}

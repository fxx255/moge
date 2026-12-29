package com.moge.app.ui.markdown

import com.moge.app.ui.theme.markdownMarkerAccent
import com.moge.app.ui.theme.markdownSelectionAlpha

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.moge.app.ui.theme.LocalAppTypeface
import com.moge.app.ui.theme.LocalBodyTextSize
import com.moge.app.data.prefs.DisplaySettings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.moge.app.R
import com.moge.app.data.llm.isPlaceholderReply
import com.moge.app.data.parse.findFigureAnchors

internal fun isReplyPlaceholder(content: String): Boolean =
    isPlaceholderReply(content)

/**
 * 回答正文渲染。
 *
 * 模型偶尔会输出 JLatexMath 解析不了的 LaTeX（缺右括号、残留 \tag、aligned 前导非法字符等），
 * 插件默认行为是把 ParseException 包成 RuntimeException 抛出，会在 UI 线程把 App 带崩。
 * 这里做三层兜底：单条公式失败画占位 → 整段渲染失败回退纯文本 → 异常写入本地日志便于定位。
 */
/**
 * 表格画布相对气泡宽度的**最大**放大倍数。
 *
 * 只在表格自然宽度放不下时才撑宽，且撑到「刚好够」为止。早期版本是**无条件**乘 1.8，
 * 于是只有两三列短文字的窄表格也被拉成 1.8 倍 —— 用户反馈「宽度富裕很多但依然控了
 * 很大」，右侧一大半被顶到屏幕外，还得手动横拖才看得到。现在 1.8 只是上限。
 */

/** 正文 Markdown 字号（sp）。估算表格自然宽度时必须与 TextView 的实际字号一致。 */
internal val MARKDOWN_TEXT_SIZE_SP = DisplaySettings.DEFAULT_BODY_TEXT_SIZE_SP.toFloat()

/**
 * 估算表格宽度时的安全余量。
 *
 * 估算本身是近似的（中英文混排、行内公式都算不精确），留点余量避免「刚好差一点」
 * 导致单元格被换行挤压。宁可多撑一点点，也不要把公式挤变形。
 */

/** 一段回答的渲染片段。 */
internal data class MarkdownChunkSpec(val text: String, val isTable: Boolean)

/**
 * 把回答按「表格块 / 非表格块」切开。
 *
 * 目的是让渲染层单独对表格启用横向滚动：Markwon 的表格会压缩到容器宽度，
 * 窄气泡里单元格内容（尤其行内公式）会被挤成一团——公式被压成小字号、
 * 中文竖排。切开后表格按更宽的画布绘制，放不下时可以左右滑。
 * 代码围栏内的 `|` 不算表格。
 */
internal fun splitMarkdownTableBlocks(markdown: String): List<MarkdownChunkSpec> {
    if ('|' !in markdown) {
        val text = markdown.trimEnd('\n')
        return if (markdown.isEmpty()) emptyList() else listOf(MarkdownChunkSpec(text, isTable = false))
    }
    val lines = markdown.split('\n')
    val chunks = mutableListOf<MarkdownChunkSpec>()
    val text = StringBuilder()
    var fence: String? = null

    fun flushText() {
        if (text.isNotEmpty()) {
            chunks += MarkdownChunkSpec(text.toString().trimEnd('\n'), isTable = false)
            text.clear()
        }
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            val marker = if (trimmed.startsWith("```")) "```" else "~~~"
            fence = if (fence == null) marker else if (fence == marker) null else fence
            text.append(line).append('\n')
            i++
            continue
        }
        if (fence != null) {
            text.append(line).append('\n')
            i++
            continue
        }
        val header = lines.getOrNull(i + 1)
        if ('|' in line && header != null && isMarkdownTableSeparator(header)) {
            flushText()
            val table = StringBuilder().append(line).append('\n').append(header).append('\n')
            var j = i + 2
            while (j < lines.size && '|' in lines[j]) {
                table.append(lines[j]).append('\n')
                j++
            }
            chunks += MarkdownChunkSpec(table.toString().trimEnd('\n'), isTable = true)
            i = j
            continue
        }
        text.append(line).append('\n')
        i++
    }
    flushText()
    return chunks
}

/**
 * 助手回答正文：把生成的图表**插进正文里**，而不是统一堆在气泡末尾。
 *
 * v1.0.23 的 bug：`InlineGeneratedImage` 直接追加在 `MarkdownAnswer` 之后的
 * Column 末尾，于是「正文里说『见图 1』」和真正的图隔着好几段文字，
 * 用户反馈「图像没有嵌入在文字中间，而是附加在消息气泡末尾」。
 *
 * 现在的做法是解析正文里的插图锚点，按锚点把内容切成
 * 「文字段 / 图 / 文字段 / 图 …」交替渲染：
 * - 识别独立成行或夹在句子里的 `[[FIGURE:1]]`（1-based，对应图片槽位）
 * - 同一正文里重复引用只显示一次图，Markdown 代码示例里的标记保持原样
 * - 没有锚点时：正文照常渲染，图表统一接在末尾（旧行为兜底，不会丢图）
 *
 * @param segments 已解析出的「文字/图」交替片段
 */
@Composable
internal fun AnswerMarkdownBody(
    content: String,
    imagePaths: List<String>,
    onImageClick: (List<String>, Int) -> Unit,
) = AnswerMarkdownBody(content, imagePaths, onImageClick, appendUnreferencedImages = true)

@Composable
internal fun AnswerMarkdownBody(
    content: String,
    imagePaths: List<String>,
    onImageClick: (List<String>, Int) -> Unit,
    appendUnreferencedImages: Boolean,
) {
    val segments = remember(content, imagePaths.size) { splitFigureSegments(content, imagePaths.size) }
    val visibleIndices = remember(imagePaths) { imagePaths.indices.filter { imagePaths[it].isNotBlank() } }
    val viewerImages = remember(imagePaths) { visibleIndices.map { imagePaths[it] } }
    val hasInlineFigure = segments.any { it.figureIndex != null }
    if (!hasInlineFigure) {
        // 没有可用的图锚点时，正文中的缺图提示仍然保留，未引用图片照常接在末尾。
        val plainText = remember(segments) {
            segments.joinToString("\n\n") { it.text }.trim()
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (plainText.isNotBlank()) key("text") { MarkdownAnswer(plainText) }
            (if (appendUnreferencedImages) imagePaths else emptyList()).forEachIndexed { index, path ->
                key("figure-$index-$path") {
                    if (path.isBlank()) FailedFigureHint(index)
                    else InlineFigure(path = path, number = index + 1, onClick = { onImageClick(viewerImages, visibleIndices.indexOf(index)) })
                }
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        segments.forEachIndexed { segmentIndex, segment ->
            key("seg-$segmentIndex-${segment.figureIndex?.let { imagePaths.getOrNull(it) }.orEmpty()}") {
                if (segment.figureIndex != null) {
                    val index = segment.figureIndex
                    // 槽位为空串表示该图渲染失败，保留编号并显示缺图提示。
                    val path = imagePaths.getOrNull(index)
                    if (!path.isNullOrBlank() && index in imagePaths.indices) {
                        InlineFigure(path = path, number = index + 1, onClick = { onImageClick(viewerImages, visibleIndices.indexOf(index)) })
                    } else if (index in imagePaths.indices) {
                        FailedFigureHint(index)
                    }
                } else if (segment.text.isNotBlank()) {
                    MarkdownAnswer(segment.text)
                }
            }
        }
        val anchored = segments.mapNotNull { it.figureIndex }.toSet()
        imagePaths.indices.filter { appendUnreferencedImages && it !in anchored }.forEach { index ->
            key("tail-$index-${imagePaths[index]}") {
                if (imagePaths[index].isBlank()) FailedFigureHint(index)
                else InlineFigure(
                    path = imagePaths[index],
                    number = index + 1,
                    onClick = { onImageClick(viewerImages, visibleIndices.indexOf(index)) },
                )
            }
        }
    }
}

/** 正文片段：要么是一段 Markdown 文字，要么指向某张生成图（0-based）。 */
internal data class FigureSegment(val text: String, val figureIndex: Int?)

/**
 * 按正文里的 `[[FIGURE:n]]` 切分，代码示例不参与。行内引用改为可读图号，
 * 图片放在该行完整文字之后，避免把标点或括号拆到图片的另一侧。
 * `figureCount` 是包含失败图片的槽位数；没有对应槽位时留下可读提示。
 * 同一张图只在首次引用处显示，后续行内引用转为「图 n」。
 * 流式正文的最后一行可能还在增长：先显示行内图号，等换行或收尾再插图。
 */
internal fun splitFigureSegments(
    content: String,
    figureCount: Int,
    deferTrailingInline: Boolean = false,
): List<FigureSegment> {
    val anchors = findFigureAnchors(content)
    if (anchors.isEmpty()) return listOf(FigureSegment(content, null))

    val seen = mutableSetOf<String>()
    val segments = mutableListOf<FigureSegment>()
    val text = StringBuilder()
    val pendingInline = mutableListOf<Int>()
    var cursor = 0

    fun flushText() {
        val value = text.toString().trim('\r', '\n')
        if (value.isNotBlank()) segments += FigureSegment(value, null)
        text.clear()
    }

    fun flushInlineFigures() {
        if (pendingInline.isEmpty()) return
        flushText()
        pendingInline.forEach { segments += FigureSegment("", it) }
        pendingInline.clear()
    }

    fun appendUntil(end: Int) {
        val lineEnd = content.indexOf('\n', cursor)
        if (pendingInline.isNotEmpty() && lineEnd >= cursor && lineEnd < end) {
            text.append(content, cursor, lineEnd)
            flushInlineFigures()
            cursor = lineEnd + 1
        }
        text.append(content, cursor, end)
        cursor = end
    }

    anchors.forEach { anchor ->
        appendUntil(anchor.range.first)
        val number = anchor.numberText.trimStart('0').ifEmpty { "0" }
        val index = anchor.number?.takeIf { it > 0 }?.minus(1)
        if (!seen.add(number)) {
            if (!anchor.isStandalone) text.append("图 $number")
        } else if (index != null && index in 0 until figureCount) {
            if (anchor.isStandalone) {
                flushInlineFigures()
                flushText()
                segments += FigureSegment("", index)
            } else {
                text.append("图 $number")
                pendingInline += index
            }
        } else {
            text.append("（图 $number 未能生成）")
        }
        cursor = anchor.range.last + 1
    }
    appendUntil(content.length)
    if (!deferTrailingInline) flushInlineFigures()
    flushText()
    return segments.ifEmpty { listOf(FigureSegment("", null)) }
}

/**
 * 回答正文渲染。
 *
 * 模型偶尔会输出 JLatexMath 解析不了的 LaTeX（缺右括号、残留 \tag、aligned 前导非法字符等），
 * 插件默认行为是把 ParseException 包成 RuntimeException 抛出，会在 UI 线程把 App 带崩。
 * 这里做三层兜底：单条公式失败画占位 → 整段渲染失败回退纯文本 → 异常写入本地日志便于定位。
 *
 * 含表格的回答按块拆开渲染，表格单独走「更宽画布 + 横向滚动」。
 */
@Composable
internal fun MarkdownAnswer(content: String) {
    val answer = remember(content) { splitAnswerCitations(content) }
    if (answer.documents.isEmpty()) {
        MarkdownProse(content)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (answer.body.isNotBlank()) MarkdownProse(answer.body)
            DocumentCitationFooter(answer.documents)
        }
    }
}

@Composable
private fun MarkdownProse(content: String) {
    val chunks = remember(content) { splitMarkdownTableBlocks(content) }
    // 绝大多数回答不含表格：沿用原来的单块路径，零回归
    if (chunks.none { it.isTable }) {
        MarkdownChunk(content, fixedWidthPx = null)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        chunks.forEachIndexed { index, chunk ->
            key(index) {
                if (chunk.isTable) MarkdownTableBlock(chunk.text)
                else MarkdownChunk(chunk.text, fixedWidthPx = null)
            }
        }
    }
}

/**
 * 由 AndroidView 的正常测量流程决定高度。
 * Markwon 在表格首次绘制和公式异步加载后会 setText/requestLayout，Interop 随之重新测量。
 * 不能用固定 height 缓存截住该请求，也不能在 Compose 布局之外反复 measure 同一个 View：
 * 前者留下陈旧的兄弟节点位置，后者让 View 的 measuredHeight 与 Compose 的格位不一致。
 */
private data class MarkdownRenderStamp(val key: String, val renderedText: String)

internal fun renderMarkdownIfChanged(
    view: android.widget.TextView,
    content: String,
    widthPx: Int,
    textColor: Int,
    linkColor: Int,
    wrapFormulas: Boolean = true,
    stableLayout: Boolean = false,
) {
    if (widthPx <= 0) return
    val renderKey = "$content|$widthPx|$textColor|$linkColor|$wrapFormulas|$stableLayout"
    val stamp = view.getTag(R.id.markdown_render_key) as? MarkdownRenderStamp
    if (stamp?.key == renderKey && stamp.renderedText == view.text.toString()) return
    renderMarkdown(view, content, widthPx, textColor, linkColor, wrapFormulas, stableLayout)
    view.setTag(R.id.markdown_render_key, MarkdownRenderStamp(renderKey, view.text.toString()))
}

@Composable
internal fun MarkdownChunk(
    content: String,
    fixedWidthPx: Int?,
    selectable: Boolean = true,
    textAlignment: Int = android.view.View.TEXT_ALIGNMENT_GRAVITY,
    bold: Boolean = false,
    wrapFormulas: Boolean = true,
    stableLayout: Boolean = false,
) {
    val readingBlock = rememberReadingBlock()
    val selectionScrollHost = LocalSelectionScrollHost.current
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val linkColor = MaterialTheme.colorScheme.primary.toArgb()
    val markerColor = markdownMarkerAccent()
    val selectionAlpha = markdownSelectionAlpha()
    val listMarkers = com.moge.app.ui.theme.LocalListMarkerSettings.current
    val selectionSurfaceColor = MaterialTheme.colorScheme.surface.toArgb()
    val density = LocalDensity.current
    val bodyTypeface = LocalAppTypeface.current
    val localeTag = androidx.compose.ui.platform.LocalConfiguration.current.locales.toLanguageTags()
    val bodyTextSize = LocalBodyTextSize.current
    val fontSizePx = with(density) { bodyTextSize.toPx() }
    val widthModifier = if (fixedWidthPx != null) {
        Modifier.width(with(density) { fixedWidthPx.coerceAtLeast(1).toDp() })
    } else {
        Modifier.fillMaxWidth()
    }
    // Obtain the actual constrained width before creating the native View. Waiting
    // for onSizeChanged left its first LazyColumn placement measured as empty text;
    // detached/premeasured items could keep that single-line slot until another scroll.
    BoxWithConstraints(widthModifier) {
        val renderWidthPx = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        key(bodyTypeface, localeTag, textColor, linkColor, markerColor, listMarkers, selectionSurfaceColor, selectionAlpha, fontSizePx, selectable, selectionScrollHost, textAlignment, bold) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().clipToBounds()
                    .onGloballyPositioned { readingBlock?.coordinates = it },
                factory = { context ->
                    createMarkdownTextView(context, textColor, linkColor, markerColor = markerColor,
                        selectable = selectable, fontSizePx = fontSizePx, listMarkers = listMarkers,
                        selectionScrollHost = selectionScrollHost, selectionSurfaceColor = selectionSurfaceColor,
                        selectionAlpha = selectionAlpha, bodyTypeface = bodyTypeface).also { view ->
                        readingBlock?.view = view
                        view.textAlignment = textAlignment
                        if (bold) view.setTypeface(view.typeface, android.graphics.Typeface.BOLD)
                        renderMarkdownIfChanged(view, content, renderWidthPx, textColor, linkColor, wrapFormulas, stableLayout)
                    }
                },
                update = { view ->
                    readingBlock?.view = view
                    // Also recover stale native text when an existing View reattaches.
                    renderMarkdownIfChanged(view, content, renderWidthPx, textColor, linkColor, wrapFormulas, stableLayout)
                },
            )
        }
    }
}

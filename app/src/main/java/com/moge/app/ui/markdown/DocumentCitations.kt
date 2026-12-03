package com.moge.app.ui.markdown

import org.commonmark.node.Code
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import java.net.URI
import java.net.URLDecoder

internal data class DocumentCitation(val locator: String, val destination: String, val page: Int?)
internal data class CitedDocument(val id: String, val name: String, val citations: List<DocumentCitation>)
internal data class AnswerCitations(val body: String, val documents: List<CitedDocument> = emptyList())

private val sourceMarker = Regex("(?m)^来源[：:]")
private val sourceSeparators = Regex("[\\s；;，、,]*")
private val citationParser = Parser.builder().build()

/** Group the generated source footer for display while keeping the original answer and links intact. */
internal fun splitAnswerCitations(markdown: String): AnswerCitations {
    if ("moge-document://" !in markdown) return AnswerCitations(markdown)
    val marker = sourceMarker.findAll(markdown).lastOrNull() ?: return AnswerCitations(markdown)
    val paragraph = citationParser.parse(markdown).lastChild as? Paragraph ?: return AnswerCitations(markdown)
    val prefix = (paragraph.firstChild as? Text)?.literal ?: return AnswerCitations(markdown)
    val matchedPrefix = sourceMarker.find(prefix)?.value ?: return AnswerCitations(markdown)
    if (!prefix.removePrefix(matchedPrefix).matches(sourceSeparators)) return AnswerCitations(markdown)

    val documents = linkedMapOf<String, CitedDocument>()
    var child = paragraph.firstChild.next
    while (child != null) {
        when (child) {
            is Link -> {
                val destination = child.destination
                val uri = runCatching { URI(destination) }.getOrNull() ?: return AnswerCitations(markdown)
                val id = uri.host?.takeIf { uri.scheme == "moge-document" && uri.userInfo == null && uri.port == -1 }
                    ?: return AnswerCitations(markdown)
                val encodedLocator = uri.rawQuery.orEmpty().split('&')
                    .firstOrNull { it.startsWith("locator=") }?.removePrefix("locator=")
                    ?: return AnswerCitations(markdown)
                val locator = runCatching { URLDecoder.decode(encodedLocator, "UTF-8") }.getOrDefault("")
                val label = plainLinkLabel(child)
                if (locator.isBlank() || label.isBlank()) return AnswerCitations(markdown)
                val name = label.removeSuffix(" · $locator").trim().ifBlank { label }
                val page = locator.takeIf { it.startsWith("page:") }?.substringAfter(':')?.toIntOrNull()?.takeIf { it > 0 }
                val citation = DocumentCitation(locator, destination, page)
                val group = documents[id] ?: CitedDocument(id, name, emptyList())
                documents[id] = if (group.citations.any { it.locator == locator }) group
                    else group.copy(citations = group.citations + citation)
            }
            is Text -> if (!child.literal.matches(sourceSeparators)) return AnswerCitations(markdown)
            is SoftLineBreak, is HardLineBreak -> Unit
            else -> return AnswerCitations(markdown)
        }
        child = child.next
    }
    return if (documents.isEmpty()) AnswerCitations(markdown)
        else AnswerCitations(markdown.substring(0, marker.range.first).trimEnd(), documents.values.toList())
}

private fun plainLinkLabel(node: Node): String = when (node) {
    is Text -> node.literal
    is Code -> node.literal
    is SoftLineBreak, is HardLineBreak -> " "
    else -> buildString {
        var child = node.firstChild
        while (child != null) {
            append(plainLinkLabel(child))
            child = child.next
        }
    }
}

package com.moge.app.ui.solve

/** Each line stays inside the quote, even if the selected prose contains blank paragraphs. */
internal data class QuotedQuestion(val text: String, val excerpt: String? = null) {
    fun message(): String {
        if (excerpt.isNullOrBlank()) return text
        val block = "> 「" + excerpt.replace("\n", "\n> ") + "」"
        return if (text.isEmpty()) block else "$block\n\n$text"
    }

    companion object {
        fun fromMessage(source: String): QuotedQuestion {
            if (!source.startsWith("> 「")) return QuotedQuestion(source)
            val block = source.substringBefore("\n\n")
            if (!block.endsWith("」") || block.lineSequence().any { !it.startsWith("> ") }) {
                return QuotedQuestion(source)
            }
            val excerpt = block.removePrefix("> 「").dropLast(1).replace("\n> ", "\n")
            if (excerpt.isBlank()) return QuotedQuestion(source)
            return QuotedQuestion(source.substringAfter("\n\n", ""), excerpt)
        }
    }
}

/** Only the compact view is shortened. Do not split a surrogate pair at the limit. */
internal fun quotePreview(source: String): String {
    if (source.length <= 280) return source
    val end = if (source[279].isHighSurrogate() && source[280].isLowSurrogate()) 279 else 280
    return source.substring(0, end) + "…"
}

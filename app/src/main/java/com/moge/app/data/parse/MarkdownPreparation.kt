package com.moge.app.data.parse

/** Repair model formatting only in prose; code examples must retain their literal escapes. */
internal fun prepareReplyMarkdown(source: String): String {
    val out = StringBuilder(source.length)
    val codeRanges = mutableListOf<IntRange>()
    var proseStart = 0
    var scanFrom = 0
    while (scanFrom < source.length) {
        val token = CODE_TOKEN.find(source, scanFrom) ?: break
        val marker = token.groups[1]?.value
        val end = if (marker != null) {
            val closing = Regex("(?m)^[ \\t]{0,3}" + Regex.escape(marker.first().toString()) +
                "{${marker.length},}[ \\t]*(?:\\n|$)").find(source, token.range.last + 1)
            closing?.range?.last?.plus(1) ?: source.length
        } else {
            val ticks = token.value
            if (source.isEscapedMarkdownToken(token.range.first)) {
                scanFrom = token.range.last + 1
                continue
            }
            val closing = Regex("(?<!`)" + Regex.escape(ticks) + "(?!`)").find(source, token.range.last + 1)
            if (closing == null) {
                scanFrom = token.range.last + 1
                continue
            }
            closing.range.last + 1
        }
        out.append(prepareProse(source.substring(proseStart, token.range.first)))
        val codeStart = out.length
        out.append(source, token.range.first, end)
        codeRanges += codeStart until out.length
        proseStart = end
        scanFrom = end
    }
    out.append(prepareProse(source.substring(proseStart)))
    return normalizeStrongEmphasisBoundaries(out.toString(), codeRanges)
}

private fun prepareProse(source: String): String =
    normalizeTextOnlyMath(sanitizeReplyLatex(normalizeStandaloneEscapedBreaks(normalizeReplyMarkdown(source))))

/** Repair standalone escaped breaks, keeping TeX commands and braced arguments literal. */
private fun normalizeStandaloneEscapedBreaks(source: String): String {
    if ("\\n" !in source && "\\\n" !in source && "\\\r\n" !in source) return source
    var inMath = false
    var mathBraceDepth = 0
    var copiedUntil = 0
    val out = StringBuilder(source.length)
    // Older replies lost the wire escape. Require the paired definition and an actual use of u.
    val hasUVectorContext by lazy { LATIN_U_PRODUCT.containsMatchIn(source) && VECTOR_PAIR_DEFINITION.containsMatchIn(source) }
    for (token in STANDALONE_BREAK_TOKENS.findAll(source)) {
        if (source.isEscapedMarkdownToken(token.range.first)) continue
        if (token.value == "$$") {
            if (!inMath && source.hasCodeIndentAt(token.range.first)) continue
            inMath = !inMath
            mathBraceDepth = 0
            if (inMath) {
                val start = token.range.last + 1
                val slash = leadingEWithLostNewline(source, start)
                    ?: LEADING_VECTOR_U.matchAt(source, start)?.groups?.get(1)?.range?.first
                        ?.takeIf { hasUVectorContext }
                if (slash != null) {
                    out.append(source, copiedUntil, slash).append('\n')
                    copiedUntil = slash + 2 // Keep the variable and the rest of the formula.
                }
            }
        } else if (token.value == "{") {
            if (inMath) mathBraceDepth++
        } else if (token.value == "}") {
            if (inMath && mathBraceDepth > 0) mathBraceDepth--
        } else if (token.value == "\\") {
            if (inMath && mathBraceDepth == 0) {
                // Keep the physical newline. An escaped backslash (a TeX row break) is skipped above.
                out.append(source, copiedUntil, token.range.first)
                copiedUntil = token.range.last + 1
            }
        } else if (if (inMath) mathBraceDepth == 0 else !source.hasCodeIndentAt(token.range.first)) {
            // A standalone \n is not a TeX command. In particular, providers sometimes leave
            // it immediately before the closing $$, causing the entire formula to fail.
            out.append(source, copiedUntil, token.range.first).append('\n')
            copiedUntil = token.range.last + 1
        }
    }
    return out.append(source, copiedUntil, source.length).toString()
}

private fun leadingEWithLostNewline(source: String, start: Int): Int? {
    val leading = LEADING_E_COMMAND.matchAt(source, start) ?: return null
    val suffixStart = leading.range.last + 1
    val following = source.getOrNull(suffixStart)
    val hasMembershipCommand = following == '\\' && matchFormulaSuffix("ne", source, suffixStart) == FormulaSuffixMatch.MATCH
    return if (isNewlineBeforeEExpression(following, atFormulaStart = true, hasMembershipCommand)) {
        leading.groups[1]?.range?.first
    } else null
}

private val STANDALONE_BREAK_TOKENS = Regex("""\$\$|[{}]|\\(?=\r?\n)|\\n(?=[ \t]*(?:\r?\n|$|\$\$))""")
private val LEADING_E_COMMAND = Regex("""[ \t\r\n]*(\\ne)(?![A-Za-z])[ \t]*""")
private const val PRODUCT_WITH_V = """(?:\\$VECTOR_PRODUCT_COMMAND|[·⋅])[ \t]*v(?![A-Za-z])"""
private const val VECTOR_ASSIGNMENT = """(?:&[ \t]*)?=[ \t]*(?:\\left[ \t]*)?\("""
private const val PAIRED_ASSIGNMENT = """$VECTOR_ASSIGNMENT[^$]*?(?<![A-Za-z\\])v[ \t]*$VECTOR_ASSIGNMENT"""
private val LATIN_U_PRODUCT = Regex("""(?<![A-Za-z\\])u[ \t]*$PRODUCT_WITH_V""")
private val VECTOR_PAIR_DEFINITION = Regex("""(?:\\nu|(?<![A-Za-z\\])u)[ \t]*$PAIRED_ASSIGNMENT""")
private val LEADING_VECTOR_U = Regex("""\s*(?:$BEGIN_ALIGNED_PATTERN\s*)?(\\nu)(?![A-Za-z])[ \t]*(?:$PAIRED_ASSIGNMENT|$PRODUCT_WITH_V)""")

private val CODE_TOKEN = Regex("(?m)^[ \\t]{0,3}(`{3,}|~{3,})[^\\n]*(?:\\n|$)|`+")

internal fun String.isEscapedMarkdownToken(index: Int): Boolean {
    var backslashes = 0
    var before = index - 1
    while (before >= 0 && this[before--] == '\\') backslashes++
    return backslashes % 2 == 1
}

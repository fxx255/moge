package com.moge.app.data.parse

/** A line break before e can spell the TeX command \ne. A leading relation needs a left operand. */
internal fun isNewlineBeforeEExpression(
    following: Char?,
    atFormulaStart: Boolean,
    hasMembershipCommand: Boolean,
): Boolean = following == '=' ||
    atFormulaStart && (following == '^' || following == '∈' || following == '∉' || hasMembershipCommand)

/** Share the escape decision between complete and incremental JSON decoding. */
internal fun isJsonNewlineBeforeFormulaExpression(
    word: String,
    following: Char?,
    prefix: CharSequence,
    hasFormulaSuffix: Boolean = false,
): Boolean = when (word) {
    "ne" -> isNewlineBeforeEExpression(following, hasTrailingFormulaOpener(prefix), hasFormulaSuffix)
    // A JSON newline immediately before a leading u also spells the command \nu on the wire.
    "nu" -> (following == '_' || following == '=' || following == '·' || following == '⋅' || hasFormulaSuffix) &&
        hasTrailingFormulaOpener(prefix, displayOnly = true)
    else -> false
}

internal fun needsFormulaSuffixLookahead(word: String, following: Char, prefix: CharSequence): Boolean = when (word) {
    "ne" -> following == '\\' && hasTrailingFormulaOpener(prefix)
    "nu" -> (following == '\\' || following == '&') && hasTrailingFormulaOpener(prefix, displayOnly = true)
    else -> false
}

internal enum class FormulaSuffixMatch { MATCH, PARTIAL, NONE }

// Android's ICU requires both literal braces to be escaped, even though the JDK accepts a bare '}'.
internal const val BEGIN_ALIGNED_PATTERN = """\\begin\{aligned\}"""
internal const val VECTOR_PRODUCT_COMMAND = """(?:cdot|times)(?![A-Za-z])"""
private val LATEX_MEMBERSHIP_COMMAND = Regex("""\\(?:in|notin)(?![A-Za-z])""").toPattern()
private val JSON_MEMBERSHIP_COMMAND = Regex("""\\(?:\\?(?:in|notin)(?![A-Za-z])|u220[89])""").toPattern()
private val JSON_VECTOR_SUFFIX = Regex("""&[ \t]*=|\\(?:\\?$VECTOR_PRODUCT_COMMAND|u(?:00[bB]7|22[cC]5))""").toPattern()
// The JSON wire can have an extra backslash before the decoded TeX command.
private val LEADING_ALIGNED_ENVIRONMENT = Regex("""(?:\\)?$BEGIN_ALIGNED_PATTERN$""")

/** Include the command boundary so, for example, \infty stays distinct from \in. */
internal fun matchFormulaSuffix(
    word: String,
    source: CharSequence,
    start: Int = 0,
    jsonWire: Boolean = false,
    complete: Boolean = true,
): FormulaSuffixMatch {
    val pattern = when (word) {
        "ne" -> if (jsonWire) JSON_MEMBERSHIP_COMMAND else LATEX_MEMBERSHIP_COMMAND
        "nu" -> JSON_VECTOR_SUFFIX
        else -> return FormulaSuffixMatch.NONE
    }
    val matcher = pattern.matcher(source).region(start, source.length)
    val matched = matcher.lookingAt()
    // A stream chunk can end in the middle of a command or just before its word boundary.
    if (!complete && (if (matched) matcher.requireEnd() else matcher.hitEnd())) return FormulaSuffixMatch.PARTIAL
    return if (matched) FormulaSuffixMatch.MATCH else FormulaSuffixMatch.NONE
}

/** Accept decoded whitespace and the escaped whitespace still present on the JSON wire. */
private fun hasTrailingFormulaOpener(prefix: CharSequence, displayOnly: Boolean = false): Boolean {
    var end = formulaWhitespaceStart(prefix, prefix.length)
    if (displayOnly && end > 0 && prefix[end - 1] == '}') {
        val tailStart = (end - 20).coerceAtLeast(0)
        val aligned = LEADING_ALIGNED_ENVIRONMENT.find(prefix.subSequence(tailStart, end))
        if (aligned != null) end = formulaWhitespaceStart(prefix, tailStart + aligned.range.first)
    }
    if (end == 0) return false
    if (prefix[end - 1] == '$') {
        var start = end - 1
        if (start > 0 && prefix[start - 1] == '$') start--
        return (!displayOnly || end - start == 2) && (start == 0 || prefix[start - 1] != '\\')
    }
    return end >= 2 && prefix[end - 2] == '\\' &&
        (prefix[end - 1] == '[' || !displayOnly && prefix[end - 1] == '(')
}

private fun formulaWhitespaceStart(prefix: CharSequence, from: Int): Int {
    var end = from
    while (end > 0) {
        if (prefix[end - 1].isWhitespace()) {
            end--
            continue
        }
        if (prefix[end - 1] in "nrt" && end >= 2 && prefix[end - 2] == '\\') {
            var start = end - 2
            while (start > 0 && prefix[start - 1] == '\\') start--
            if (end - 1 - start <= 2) {
                end = start
                continue
            }
        }
        break
    }
    return end
}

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
    hasMembershipCommand: Boolean = false,
): Boolean = when (word) {
    "ne" -> isNewlineBeforeEExpression(following, hasTrailingFormulaOpener(prefix), hasMembershipCommand)
    // A newline before a display formula's subscripted u also spells \nu_.
    "nu" -> following == '_' && hasTrailingFormulaOpener(prefix, displayOnly = true)
    else -> false
}

internal fun needsMembershipLookahead(word: String, following: Char, prefix: CharSequence): Boolean =
    word == "ne" && following == '\\' && hasTrailingFormulaOpener(prefix)

internal enum class MembershipCommandMatch { MATCH, PARTIAL, NONE }

private val LATEX_MEMBERSHIP_COMMAND = Regex("""\\(?:in|notin)(?![A-Za-z])""").toPattern()
private val JSON_MEMBERSHIP_COMMAND = Regex("""\\(?:\\?(?:in|notin)(?![A-Za-z])|u220[89])""").toPattern()

/** Match just the next command, including its boundary so \infty stays distinct from \in. */
internal fun matchMembershipCommand(
    source: CharSequence,
    start: Int = 0,
    jsonWire: Boolean = false,
    complete: Boolean = true,
): MembershipCommandMatch {
    val pattern = if (jsonWire) JSON_MEMBERSHIP_COMMAND else LATEX_MEMBERSHIP_COMMAND
    val matcher = pattern.matcher(source).region(start, source.length)
    val matched = matcher.lookingAt()
    // A stream chunk can end in the middle of a command or just before its word boundary.
    if (!complete && (if (matched) matcher.requireEnd() else matcher.hitEnd())) return MembershipCommandMatch.PARTIAL
    return if (matched) MembershipCommandMatch.MATCH else MembershipCommandMatch.NONE
}

/** Accept decoded whitespace and the escaped whitespace still present on the JSON wire. */
private fun hasTrailingFormulaOpener(prefix: CharSequence, displayOnly: Boolean = false): Boolean {
    var end = prefix.length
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
    if (end == 0) return false
    if (prefix[end - 1] == '$') {
        var start = end - 1
        if (start > 0 && prefix[start - 1] == '$') start--
        return (!displayOnly || end - start == 2) && (start == 0 || prefix[start - 1] != '\\')
    }
    return end >= 2 && prefix[end - 2] == '\\' &&
        (prefix[end - 1] == '[' || !displayOnly && prefix[end - 1] == '(')
}

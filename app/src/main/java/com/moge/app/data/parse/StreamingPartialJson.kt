package com.moge.app.data.parse

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * A prefix reader for a single tool argument object. Only an unfinished suffix may
 * be dropped. Never use the preview in a tool call, in an answer, or as stored data.
 */
internal object StreamingPartialJson {
    private const val MAX_CHARS = 82_000 // 80k spec + envelope
    private const val MAX_DEPTH = 40

    fun objectOrNull(source: String): JsonObject? {
        if (source.length !in 1..MAX_CHARS) return null
        return try {
            Json.parseToJsonElement(Reader(source).complete()) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private class Reader(val source: String) {
        private var pos = 0
        private val result = StringBuilder(source.length + MAX_DEPTH)
        private val current get() = source.getOrNull(pos)

        fun complete(): String {
            whitespace()
            require(current == '{')
            container(1)
            whitespace()
            require(current == null)
            return result.toString()
        }

        private fun container(depth: Int) {
            require(depth <= MAX_DEPTH)
            val obj = current == '{'
            val close = if (obj) '}' else ']'
            result.append(source[pos++])
            whitespace()
            var first = true
            while (current != null && current != close) {
                val start = result.length
                if (!first) {
                    require(current == ',')
                    pos++
                    whitespace()
                    if (current == null || current == close) break
                    result.append(',')
                }
                first = false
                if (obj) {
                    require(current == '"')
                    string()
                    whitespace()
                    if (current == null) {
                        result.setLength(start) // dangling key
                        break
                    }
                    require(current == ':')
                    result.append(':')
                    pos++
                    whitespace()
                }
                when (source.getOrNull(pos)) {
                    '{', '[' -> container(depth + 1)
                    '"' -> string()
                    null -> result.setLength(start)
                    else -> if (!primitive()) result.setLength(start)
                }
                whitespace()
            }
            if (current == close) pos++
            result.append(close)
        }

        private fun whitespace() {
            while (pos < source.length && source[pos] in " \n\r\t") pos++
        }

        private fun string() {
            val start = pos++
            var safe = pos
            var high = false
            while (pos < source.length) {
                val c = source[pos++]
                if (c == '"') {
                    require(!high)
                    result.append(source, start, pos)
                    return
                }
                require(c >= ' ')
                val decoded = if (c != '\\') c else {
                    val escape = current ?: break
                    pos++
                    if (escape == 'u') {
                        val end = pos + 4
                        while (pos < end && pos < source.length) {
                            val digit = source[pos++]
                            require(digit in '0'..'9' || digit in 'A'..'F' || digit in 'a'..'f')
                        }
                        if (pos < end) break
                        source.substring(end - 4, end).toInt(16).toChar()
                    } else {
                        require(escape in "\"\\/bfnrt")
                        escape
                    }
                }
                require(high == decoded.isLowSurrogate())
                high = decoded.isHighSurrogate()
                if (!high) safe = pos
            }
            result.append(source, start, safe).append('"')
        }

        private fun primitive(): Boolean {
            val start = pos
            val word = when (current) {
                't' -> "true"
                'f' -> "false"
                'n' -> "null"
                else -> null
            }
            if (word != null) {
                for (c in word) {
                    if (current == null) return false
                    require(current == c)
                    pos++
                }
                result.append(word)
                return true
            }
            if (current == '-') pos++
            if (current == null) return false
            if (current == '0') pos++ else digits()
            var end = pos
            if (current == '.') {
                pos++
                if (current != null) {
                    digits()
                    end = pos
                }
            }
            if (current == 'e' || current == 'E') {
                pos++
                if (current == '-' || current == '+') pos++
                if (current != null) {
                    digits()
                    end = pos
                }
            }
            // A truncated decimal or exponent can still display the mantissa.
            require(end - start <= 512)
            val number = source.substring(start, end)
            require(number.toDoubleOrNull()?.isFinite() == true)
            result.append(number)
            return true
        }

        private fun digits() {
            val before = pos
            while (pos < source.length && source[pos] in '0'..'9') pos++
            require(pos != before)
        }
    }
}

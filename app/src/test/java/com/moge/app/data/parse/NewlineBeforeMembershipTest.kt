package com.moge.app.data.parse

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class NewlineBeforeMembershipTest {
    @Test fun newlineBeforeMembershipSurvivesCompleteAndFragmentedJson() {
        for (relation in listOf("\\in", " \\in ", " \\notin ", "∈", " ∉ ")) {
            for ((open, close) in listOf("$$" to "$$", "\\[" to "\\]")) {
                val body = "$open\n  \ne$relation\\{0001011,1001011\\}$close"
                val raw = buildJsonObject { put("reply", body); put("answer", body) }.toString()
                val variants = setOf(raw, raw.replace("\\\\", "\\"),
                    raw.replace("∈", "\\u2208").replace("∉", "\\u2209"))
                for (variant in variants) assertDecoders(body, variant)
                assertEquals(body, ReplyParser.parse(raw.substringBefore(",\"answer\""), normalizeMarkdown = false).reply)
            }
        }
    }

    @Test fun savedMembershipFormulasAreRepairedOnDisplay() {
        for (relation in listOf("\\in", " \\notin ", "∈", " ∉ ")) {
            val legacy = "可能的错误图样为\n\n$$\\ne$relation\\{0001011,1001011\\}$$"
            val prepared = prepareReplyMarkdown(legacy)
            assertEquals(legacy.replace("\\ne", "\ne"), prepared)
            assertEquals(prepared, prepareReplyMarkdown(prepared))
        }
    }

    @Test fun inequalitiesAndDifferentCommandsKeepTheirBackslashes() {
        for (body in listOf("\$\$\\ne\\infty\$\$", "\$\$x\\ne\\infty\$\$", "\$\$x\\neq 0\$\$")) {
            assertDecoders(body, """{"reply":"$body","answer":"$body"}""")
            assertEquals(body, prepareReplyMarkdown(body))
        }
        val code = "`\$\$\\ne\\in A\$\$`\n\n```latex\n\$\$\\ne\\in A\$\$\n```"
        assertEquals(code, prepareReplyMarkdown(code))
        val explicit = "$$\\ne\\in A$$"
        assertDecoders(explicit, buildJsonObject { put("reply", explicit); put("answer", explicit) }.toString())
    }

    @Test fun truncatedMembershipLookaheadFlushesAtEndOfInputAndClearsOnReset() {
        val decoder = IncrementalReplyDecoder()
        decoder.append("""{"reply":"$$\ne\\in""")
        assertEquals("$$\ne\\in", decoder.finish())

        decoder.reset()
        decoder.append("""{"reply":"$$\ne\\i""")
        assertEquals("$$\\ne\\i", decoder.finish())

        decoder.reset()
        decoder.append("""{"reply":"$$\ne\\i""")
        decoder.reset()
        decoder.append("""{"reply":"新回答"}""")
        assertEquals("新回答", decoder.finish())
    }

    private fun assertDecoders(body: String, raw: String) {
        val parsed = ReplyParser.parse(raw, normalizeMarkdown = false)
        assertEquals(raw, body, parsed.reply)
        assertEquals(raw, body, parsed.finalAnswer)
        for (key in listOf("reply", "answer")) {
            for (split in 0..raw.length) {
                val decoder = IncrementalReplyDecoder(key)
                val shown = decoder.append(raw.take(split)) + decoder.append(raw.drop(split))
                assertEquals("key=$key split=$split raw=$raw", body, shown)
                assertEquals(body, decoder.finish())
            }
        }
    }
}

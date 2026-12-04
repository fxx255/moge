package com.moge.app.data.parse

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class NewlineBeforeSubscriptedUTest {
    @Test
    fun displayFormulaKeepsNewlineBeforeSubscriptedUInReplyAndAnswer() {
        val bodies = listOf(
            "依次得到\n\n\$\$\nu_1=-1+2=1,\n\$\$",
            "\$\$\nu _{1}=1\$\$",
            "\\[\nu_{1}=1\n\\]",
        )
        for (body in bodies) {
            val raw = buildJsonObject { put("reply", body); put("answer", body) }.toString()
            val parsed = ReplyParser.parse(raw, normalizeMarkdown = false)
            assertEquals(body, parsed.reply)
            assertEquals(body, parsed.finalAnswer)
            assertEquals(body, ReplyParser.parse(raw.dropLast(2), normalizeMarkdown = false).reply)

            for (key in listOf("reply", "answer")) {
                for (split in 0..raw.length) {
                    val decoder = IncrementalReplyDecoder(key)
                    val displayed = decoder.append(raw.take(split)) + decoder.append(raw.drop(split))
                    assertEquals("key=$key split=$split", body, displayed)
                    assertEquals(body, decoder.finish())
                }
            }
        }
    }

    @Test
    fun explicitlyEscapedGreekNuAndUnambiguousLooseLatexArePreserved() {
        val greek = "\$\$\\nu_1=1\$\$"
        val escaped = buildJsonObject { put("reply", greek) }.toString()
        assertEquals(greek, ReplyParser.parse(escaped, normalizeMarkdown = false).reply)
        assertEquals(greek, decodeReplyIncremental(escaped))

        val expected = "$\\nu_1$ 以及 \$\$x+\\nu_1+\\nu^2+\\nabla f\$\$"
        val loose = """{"reply":"$expected"}"""
        assertEquals(expected, ReplyParser.parse(loose, normalizeMarkdown = false).reply)
        assertEquals(expected, decodeReplyIncremental(loose))
    }
}

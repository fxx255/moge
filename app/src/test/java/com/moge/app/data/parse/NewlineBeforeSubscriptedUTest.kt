package com.moge.app.data.parse

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class NewlineBeforeSubscriptedUTest {
    @Test
    fun displayFormulaKeepsNewlineBeforeLeadingUInReplyAndAnswer() {
        val bodies = listOf(
            "依次得到\n\n\$\$\nu_1=-1+2=1,\n\$\$",
            "\$\$\nu _{1}=1\$\$",
            "\\[\nu_{1}=1\n\\]",
            "令\n\n\$\$\nu=(x_1,\\sqrt{a}(x_1+x_2)),\\qquad v=(y_1,\\sqrt{a}(y_1+y_2)).\n\$\$",
            "\$\$\nu \\cdot v=x_1y_1+a(x_1+x_2)(y_1+y_2)\n\$\$",
            "\\[\nu⋅v=x_1y_1\n\\]",
            "\$\$\n\\begin{aligned}\nu \\cdot v &= x_1y_1 \\\\\n&=\\alpha^T A\\beta\n\\end{aligned}\n\$\$",
            "\$\$\n\\begin{aligned}\nu &= (x_1,x_2)\n\\end{aligned}\n\$\$",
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

    @Test fun savedVectorAssignmentsAndProductsRecoverWhenTheAnswerUsesLatinU() {
        val source = "令\n\n\$\$\nu=(x_1,x_2),\\qquad v=(y_1,y_2)\n\$\$\n\n" +
            "由内积公式\n\n\$\$\nu \\cdot v=x_1y_1+x_2y_2\n\$\$\n\n因此左边是 \$\$(u\\cdot v)^2\$\$。"
        val saved = source.replace("\nu", "\\nu")
        assertEquals(source, prepareReplyMarkdown(saved))
        assertEquals(source, prepareReplyMarkdown(source))
        val genuine = "\$\$\\nu=2\$\$，\$\$\\nu \\cdot w=1\$\$，另有 \$\$u\\cdot v\$\$。"
        assertEquals(genuine, prepareReplyMarkdown(genuine))
        val uncertain = "\$\$\\nu \\cdot v=1\$\$"
        assertEquals(uncertain, prepareReplyMarkdown(uncertain))
    }

    @Test fun savedAlignedDefinitionRecoversTheSameFormulaAsAFreshReply() {
        val fresh = "\$\$\n\\begin{aligned}\nu &= (1,2), \\qquad v=(3,4)\n\\end{aligned}\n\$\$\n\n\$\$u\\cdot v=11\$\$"
        val saved = fresh.replace("\nu &", "\\nu &")
        val expected = prepareReplyMarkdown(fresh)
        assertEquals(expected, prepareReplyMarkdown(saved))
        assertEquals(expected, prepareReplyMarkdown(ReplyParser.parse(buildJsonObject { put("reply", fresh) }.toString()).reply))
    }

    @Test fun vectorProductLookaheadHandlesLooseCommandsUnicodeEscapesAndCommandBoundaries() {
        for ((wire,body) in listOf(
            """$$\nu\cdot v=1$$""" to "\$\$\nu\\cdot v=1\$\$",
            """$$\nu\u22c5v=1$$""" to "\$\$\nu⋅v=1\$\$",
            """$$\nu\cdots$$""" to "\$\$\\nu\\cdots\$\$",
        )) {
            val raw = """{"reply":"$wire"}"""
            assertEquals(body, ReplyParser.parse(raw, normalizeMarkdown = false).reply)
            val decoder = IncrementalReplyDecoder()
            val shown = raw.map { decoder.append(it.toString()) }.joinToString("")
            assertEquals(body, shown)
            assertEquals(body, decoder.finish())
        }
    }

    @Test
    fun explicitlyEscapedGreekNuAndUnambiguousLooseLatexArePreserved() {
        for (greek in listOf("\$\$\\nu_1=1\$\$", "\$\$\\nu=2\$\$", "\$\$\\nu\\cdot v=2\$\$")) {
            val escaped = buildJsonObject { put("reply", greek) }.toString()
            assertEquals(greek, ReplyParser.parse(escaped, normalizeMarkdown = false).reply)
            assertEquals(greek, decodeReplyIncremental(escaped))
        }

        val expected = "$\\nu_1$ 以及 \$\$x+\\nu_1+\\nu^2+\\nabla f\$\$"
        val loose = """{"reply":"$expected"}"""
        assertEquals(expected, ReplyParser.parse(loose, normalizeMarkdown = false).reply)
        assertEquals(expected, decodeReplyIncremental(loose))
    }
}

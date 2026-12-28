package com.moge.app.ui.solve

import org.junit.Assert.assertEquals
import org.junit.Test

class QuotedQuestionTest {
    @Test fun blankParagraphsAndQuoteLikeDelimitersRoundTrip() {
        val excerpt = "第一段」\n\n> 「第二段\n\$\$\\sqrt{x}\$\$\n"
        for (body in listOf("", "为什么？\n\n可以举例吗？")) {
            val q = QuotedQuestion(body, excerpt)
            assertEquals(q, QuotedQuestion.fromMessage(q.message()))
        }
        for (body in listOf("普通问题", "> 文本\n\n问题", "> 「未闭合", "> 「内容\n不属于引用」")) {
            assertEquals(QuotedQuestion(body), QuotedQuestion.fromMessage(body))
        }
    }

    @Test fun compactExcerptDoesNotSplitUnicodeOrTruncateTheMessage() {
        val text = "a".repeat(279) + "🍃 " + "b".repeat(100)
        assertEquals("a".repeat(279) + "…", quotePreview(text))
        assertEquals("> 「$text」\n\n为什么？", QuotedQuestion("为什么？", text).message())
    }
}

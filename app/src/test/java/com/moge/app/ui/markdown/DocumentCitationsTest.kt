package com.moge.app.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentCitationsTest {
    @Test
    fun groupsByDocumentAndPreservesFirstLinkForEachLocation() {
        val page23 = "moge-document://doc-a?locator=page%3A23"
        val markdown = """
            **回答**另见[正文链接](moge-document://doc-a?locator=page%3A1)。

            来源：[讲义 (上).pdf · page:23]($page23)；[讲义 (上).pdf · page:2](moge-document://doc-a?locator=page%3A2)；
            [同名 (上).pdf · page:8](moge-document://doc-b?locator=page%3A8)；[旧名称.pdf · page:23]($page23)
        """.trimIndent()

        val result = splitAnswerCitations(markdown)

        assertEquals(markdown.substringBefore("\n\n"), result.body)
        assertEquals(listOf("doc-a", "doc-b"), result.documents.map { it.id })
        assertEquals("讲义 (上).pdf", result.documents.first().name)
        assertEquals(listOf(23, 2), result.documents.first().citations.map { it.page })
        assertEquals(page23, result.documents.first().citations.first().destination)
        assertEquals(listOf(8), result.documents.last().citations.map { it.page })
    }

    @Test
    fun keepsOfficeLocatorsAndReturnsMalformedOrOrdinaryMarkdownUnchanged() {
        val link = "[实验讲义.docx · table:4](moge-document://lab?locator=table%3A4)"
        val grouped = splitAnswerCitations("来源：$link")
        assertEquals("", grouped.body)
        assertEquals(DocumentCitation("table:4", "moge-document://lab?locator=table%3A4", null),
            grouped.documents.single().citations.single())

        val untouched = listOf(
            "来源：$link；[网站](https://example.org/)",
            "来源：$link（这一段是正文说明）",
            "来源：$link\n\n下面还有正文。",
            "```markdown\n来源：$link",
            "正文中有一个引用 $link",
            "来源：[未知位置](moge-document://lab)",
        )
        for (value in untouched) {
            val result = splitAnswerCitations(value)
            assertEquals(value, result.body)
            assertTrue(result.documents.isEmpty())
        }
    }
}

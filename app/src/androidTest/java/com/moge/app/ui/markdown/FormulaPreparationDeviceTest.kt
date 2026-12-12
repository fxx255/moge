package com.moge.app.ui.markdown

import android.graphics.Color
import android.text.Spanned
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moge.app.data.parse.IncrementalReplyDecoder
import com.moge.app.data.parse.ReplyParser
import io.noties.markwon.image.AsyncDrawableScheduler
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.noties.jlatexmath.JLatexMathDrawable

/** Use Android's regex engine: host JVM tests alone missed the 0.9.3 class initialization failure. */
@RunWith(AndroidJUnit4::class)
class FormulaPreparationDeviceTest {
    @Test fun alignedFormulaSurvivesCompleteAndStreamingDecoding() {
        val body = "\$\$\n\\begin{aligned}\nu &= (1,2)\n\\end{aligned}\n\$\$"
        val json = buildJsonObject { put("reply", body) }.toString()
        assertEquals(body, ReplyParser.parse(json, normalizeMarkdown = false).reply)
        val decoder = IncrementalReplyDecoder()
        json.forEach { decoder.append(it.toString()) }
        assertEquals(body, decoder.finish())
    }

    @Test fun reopeningAnOrdinaryAnswerRendersItsFormulaInsteadOfRawText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val formula = """\frac{1}{2}"""
        val saved = "解答如下：\n\n\$\$\n$formula\n\$\$"
        instrumentation.runOnMainSync {
            val ink = Color.BLACK
            val view = createMarkdownTextView(instrumentation.targetContext, ink, ink, fontSizePx = 28f)
            try {
                renderMarkdown(view, "普通文字", 800, ink, ink, stableLayout = true)
                assertEquals("普通文字", view.text.toString())
                val snapshot = StreamingMarkdownTokenizer().document(saved, flush = true)
                renderStreamingMarkdown(view, snapshot, 800, ink, ink)
                val text = view.text as Spanned
                val span = text.getSpans(0, text.length, BaselineLatexSpan::class.java).single()
                assertTrue(span.drawable.result is JLatexMathDrawable)
                assertEquals(formula, selectedMarkdownText(text, text.getSpanStart(span), text.getSpanEnd(span)))
            } finally {
                AsyncDrawableScheduler.unschedule(view)
            }
        }
    }
}

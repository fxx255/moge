package com.moge.app.ui.markdown

import android.app.Application
import android.graphics.Color
import android.text.Spanned
import com.moge.app.core.LatexEngine
import com.moge.app.data.parse.IncrementalReplyDecoder
import com.moge.app.data.parse.ReplyParser
import io.noties.markwon.image.AsyncDrawableScheduler
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.noties.jlatexmath.JLatexMathDrawable

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ErrorVectorMathRenderTest {
    @Test fun savedErrorVectorSetRendersAndCopiesWithEAsTheLeftOperand() {
        val context = RuntimeEnvironment.getApplication()
        LatexEngine.init(context)
        val formula = """e \in \left\{\begin{array}{c}0001011,\\1001011,0101011,0011011,0000011,\\0001111,0001001,0001010\end{array}\right\}"""
        val saved = "可能的错误图样为\n\n\$\$\\n$formula\n\$\$"
        val view = createMarkdownTextView(context, Color.WHITE, Color.YELLOW, fontSizePx = 26f)
        try {
            renderMarkdown(view, saved, 800, Color.WHITE, Color.YELLOW)
            val text = view.text as Spanned
            val span = text.getSpans(0, text.length, BaselineLatexSpan::class.java).single()
            assertEquals(formula, span.drawable.destination.trim())
            assertEquals(formula, selectedMarkdownText(text, text.getSpanStart(span), text.getSpanEnd(span)))
            val drawable = JLatexMathDrawable.builder(span.drawable.destination).textSize(26f).build()
            assertTrue(drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0)
        } finally {
            AsyncDrawableScheduler.unschedule(view)
        }
    }

    @Test fun errorVectorRendersAndCopiesAsEInCompletedStreamedAndSavedAnswers() {
        LatexEngine.init(RuntimeEnvironment.getApplication())
        val body = """所以最可能错误图样为

$$
e=0000010,
$$

即第6位出错。对应译码码字为

$$
c=y+e=0110010.
$$"""
        val raw = buildJsonObject { put("reply", body) }.toString()
        val decoder = IncrementalReplyDecoder()
        for (char in raw) decoder.append(char.toString())
        val old = body.replace("\ne=", "\\ne=")
        for (ink in listOf(Color.BLACK, Color.WHITE)) {
            val view = createMarkdownTextView(RuntimeEnvironment.getApplication(), ink, Color.YELLOW, fontSizePx = 26f)
            try {
                for (source in listOf(ReplyParser.parse(raw).reply, decoder.finish(), old)) {
                    renderMarkdown(view, source, 600, ink, Color.YELLOW)
                    assertErrorVector(view.text as Spanned)
                    for (completed in listOf(false, true)) {
                        val snapshot = StreamingMarkdownTokenizer().update(source, flush = completed)
                        // StreamingMarkdownBody merges paragraphs into one native selection surface.
                        val merged = snapshot.copy(blocks = emptyList(), tail = source, tailStart = 0,
                            visibleEnd = source.length,
                            renderedPrefixEnd = if (completed) source.length else snapshot.renderedPrefixEnd)
                        renderStreamingMarkdown(view, merged, 600, ink, Color.YELLOW)
                        assertErrorVector(view.text as Spanned)
                    }
                }
            } finally { AsyncDrawableScheduler.unschedule(view) }
        }
    }

    private fun assertErrorVector(text: Spanned) {
        val spans = text.getSpans(0, text.length, BaselineLatexSpan::class.java).sortedBy(text::getSpanStart)
        assertEquals(listOf("e=0000010,", "c=y+e=0110010."), spans.map { it.drawable.destination.trim() })
        assertEquals("e=0000010,", selectedMarkdownText(text, text.getSpanStart(spans[0]), text.getSpanEnd(spans[0])))
    }

    @Test fun cauchySchwarzVectorsRenderAndCopyAsLatinU() {
        val context = RuntimeEnvironment.getApplication()
        LatexEngine.init(context)
        val definition = """u=(x_1,\sqrt{a}(x_1+x_2)),\qquad v=(y_1,\sqrt{a}(y_1+y_2))."""
        val product = """u\cdot v=x_1y_1+a(x_1+x_2)(y_1+y_2)."""
        val body = "令\n\n\$\$\n$definition\n\$\$\n\n有\n\n\$\$\n$product\n\$\$\n\n因此左边是 \$(u\\cdot v)^2\$。"
        val raw = buildJsonObject { put("reply", body) }.toString()
        val decoder = IncrementalReplyDecoder()
        for (char in raw) decoder.append(char.toString())
        val view = createMarkdownTextView(context, Color.WHITE, Color.YELLOW, fontSizePx = 26f)
        try {
            for (source in listOf(ReplyParser.parse(raw).reply, decoder.finish(), body.replace("\nu", "\\nu"))) {
                renderMarkdown(view, source, 1200, Color.WHITE, Color.YELLOW)
                val text = view.text as Spanned
                val spans = text.getSpans(0, text.length, BaselineLatexSpan::class.java).sortedBy(text::getSpanStart)
                assertEquals(listOf(definition, product), spans.take(2).map { it.drawable.destination.trim() })
                for ((span, formula) in spans.zip(listOf(definition, product))) {
                    assertEquals(formula, selectedMarkdownText(text, text.getSpanStart(span), text.getSpanEnd(span)))
                }
            }
        } finally {
            AsyncDrawableScheduler.unschedule(view)
        }
    }
}

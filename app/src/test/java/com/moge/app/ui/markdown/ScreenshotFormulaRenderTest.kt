package com.moge.app.ui.markdown

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Spanned
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.moge.app.ui.solve.userMathSource
import com.moge.app.data.parse.IncrementalReplyDecoder
import com.moge.app.data.parse.normalizeReplyMarkdown
import com.moge.app.data.parse.ReplyParser
import io.noties.markwon.image.AsyncDrawableScheduler
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.scilab.forge.jlatexmath.ParseException
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotFormulaRenderTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val bare = """=\arcsin\Bigl(2\sqrt{(1-x)-(1-x)^{2}}\Bigr)"""
    private val probability = """P_{0|1}=P(\text{判0}\mid\text{发1})"""

    @Before
    fun setUp() { JLatexMathAndroid.init(context) }

    private fun newView() = createMarkdownTextView(context, Color.BLACK, Color.BLUE, fontSizePx = 22f).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun spans(view: TextView): List<BaselineLatexSpan> {
        AsyncDrawableScheduler.unschedule(view)
        val text = view.text as Spanned
        assertFalse(text.toString(), text.contains('$'))
        assertFalse(text.toString(), text.contains("[部分内容无法渲染"))
        return text.getSpans(0, text.length, BaselineLatexSpan::class.java).toList()
            .sortedBy { text.getSpanStart(it) }
    }

    /** Build the exact Markwon destination, including block LF, without trimming or error fallback. */
    private fun assertSpanDraws(view: TextView, span: BaselineLatexSpan, width: Int) {
        val native = JLatexMathDrawable.builder(span.drawable.destination).textSize(view.textSize).build()
        assertTrue(native.intrinsicWidth > 0 && native.intrinsicHeight > 0)
        span.drawable.initWithKnownDimensions(width, view.textSize)
        span.drawable.setResult(native)
        view.text = view.text
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        val text = view.text as Spanned
        val start = text.getSpanStart(span)
        val end = text.getSpanEnd(span)
        assertTrue(start >= 0 && end > start)
        val metrics = Paint.FontMetricsInt()
        assertEquals(span.drawable.bounds.width(), span.getSize(view.paint, text, start, end, metrics))
        assertTrue(metrics.descent - metrics.ascent >= span.drawable.bounds.height())
        val line = view.layout.getLineForOffset(start)
        val baseline = view.totalPaddingTop + view.layout.getLineBaseline(line)
        val top = baseline - span.baselineOffset(view.paint)
        assertTrue("Formula top clipped: $top", top >= 0f)
        assertTrue("Formula bottom clipped", top + span.drawable.bounds.height() <= view.height)

        val bitmap = Bitmap.createBitmap(width, view.height, Bitmap.Config.ARGB_8888)
        try {
            // Draw the actual replacement span alone, so surrounding prose cannot satisfy the ink assertion.
            span.draw(Canvas(bitmap), text, start, end,
                view.totalPaddingLeft + view.layout.getPrimaryHorizontal(start),
                view.layout.getLineTop(line), baseline, view.layout.getLineBottom(line), view.paint)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            assertTrue("Formula span must draw visible ink", pixels.any { it ushr 24 != 0 })
        } finally { bitmap.recycle() }
    }

    @Test
    fun `exact bare arcsin source renders as a native span at phone and tablet widths`() {
        assertEquals(listOf(bare), userMathSource(bare)!!.formulas)
        for (width in listOf(320, 900)) {
            val view = newView()
            renderMarkdown(view, bare, width, Color.BLACK, Color.BLUE)
            val span = spans(view).single()
            // The block parser preserves boundary newlines. Exercise the exact destination.
            assertEquals("\n$bare\n", span.drawable.destination)
            assertSpanDraws(view, span, width)
        }
    }

    @Test
    fun `exact inline probability renders with both Chinese labels and conditional notation`() {
        val source = "误判概率为 ${'$'}$probability${'$'}。"
        assertEquals(listOf(probability), userMathSource(source)!!.formulas)
        for (width in listOf(320, 900)) {
            val view = newView()
            renderMarkdown(view, source, width, Color.BLACK, Color.BLUE)
            val span = spans(view).single()
            assertEquals(probability, span.drawable.destination)
            assertTrue(view.text.startsWith("误判概率为 "))
            assertTrue(view.text.endsWith("。"))
            assertSpanDraws(view, span, width)
        }
    }

    @Test
    fun `closed streaming probability prefix uses the same native formula span`() {
        val source = "误判概率为 ${'$'}$probability${'$'}。继续讲解"
        val view = newView()
        val snapshot = StreamingMarkdownTokenizer().update(source)
        renderStreamingMarkdown(view, snapshot, 900, Color.BLACK, Color.BLUE)
        val span = spans(view).single()
        assertEquals(probability, span.drawable.destination)
        assertTrue(view.text.endsWith("。继续讲解"))
        assertSpanDraws(view, span, 900)
    }

    @Test
    fun implicationWithNegatedConverseRendersAndCopiesFromSavedAndStreamingReplies() {
        val formula = """\text{连续}\underset{\nLeftarrow}{\xRightarrow{\qquad}}\text{存在原函数}"""
        val source = "\$\$\n$formula\n\$\$\n\n即"
        assertEquals(source, normalizeReplyMarkdown(source.replace("\\", "\\\\")))
        val raw = buildJsonObject { put("reply", source) }.toString()
        val decoder = IncrementalReplyDecoder()
        for (char in raw) decoder.append(char.toString())
        val streamed = decoder.finish()
        for (width in listOf(320, 900)) {
            for (streaming in listOf(false, true)) {
                val view = newView()
                if (streaming) {
                    val snapshot = StreamingMarkdownTokenizer().document(streamed)
                    renderStreamingMarkdown(view, snapshot, width, Color.BLACK, Color.BLUE)
                } else renderMarkdown(view, ReplyParser.parse(raw).reply, width, Color.BLACK, Color.BLUE)
                val span = spans(view).single()
                assertEquals(formula, span.drawable.destination.trim())
                assertSpanDraws(view, span, width)
                val text = view.text as Spanned
                assertEquals(formula, selectedMarkdownText(text, text.getSpanStart(span), text.getSpanEnd(span)).trim())
            }
        }
    }

    @Test
    fun `Jacobian screenshot with escaped trailing breaks renders and copies in saved and streaming replies`() {
        val formulas = listOf(
            """\left|\frac{\partial(x,y)}{\partial(t,m)}\right|""",
            """=\left|\det\begin{pmatrix}1/2&1/2\\1/2&-1/2\end{pmatrix}\right|""",
            """=\frac{1}{2},""",
        )
        val source = "Jacobi 行列式为\n\n" + formulas.mapIndexed { index, formula ->
            "\$\$$formula${if (index < 2) "\\n" else ""}\n\$\$"
        }.joinToString("\n\n")
        val raw = buildJsonObject { put("reply", source) }.toString()
        val decoder = IncrementalReplyDecoder()
        for (char in raw) decoder.append(char.toString())
        for (width in listOf(320, 900)) {
            for (body in listOf(source, ReplyParser.parse(raw).reply, decoder.finish())) {
                val view = newView()
                for (streaming in listOf(false, true)) {
                    if (streaming) {
                        val snapshot = StreamingMarkdownTokenizer().update(body)
                        val merged = snapshot.copy(blocks = emptyList(), tail = body, tailStart = 0,
                            visibleEnd = body.length)
                        renderStreamingMarkdown(view, merged, width, Color.BLACK, Color.BLUE)
                    } else renderMarkdown(view, body, width, Color.BLACK, Color.BLUE)
                    val rendered = spans(view)
                    assertEquals(formulas, rendered.map { it.drawable.destination.trim() })
                    for (span in rendered) {
                        val text = view.text as Spanned
                        assertEquals(span.drawable.destination.trim(),
                            selectedMarkdownText(text, text.getSpanStart(span), text.getSpanEnd(span)).trim())
                        assertSpanDraws(view, span, width)
                    }
                }
            }
        }
    }

    @Test
    fun `exponential screenshot retains e through JSON streaming saved rendering and copy`() {
        val formula = """e^{-j2\pi n t/T_s}=e^{-j2\pi n(u+kT_s)/T_s}=e^{-j2\pi n u/T_s}e^{-j2\pi nk}=e^{-j2\pi n u/T_s},"""
        val correct = "指数部分则变为\n\n$$\n$formula\n$$\n\n" +
            "最后一步用到了 \$\$n,k\$\$ 都是整数，所以 \$\$e^{-j2\\pi nk}=1\$\$。"
        val old = correct.replace("$$\n$formula", "$$\\n$formula")
        for (source in listOf(correct, old)) {
            val raw = buildJsonObject { put("reply", source) }.toString()
            val decoder = IncrementalReplyDecoder()
            for (char in raw) decoder.append(char.toString())
            for (body in listOf(source, ReplyParser.parse(raw).reply, decoder.finish())) {
                for (width in listOf(320, 1800)) {
                    for (streaming in listOf(false, true)) {
                        val view = newView()
                        if (streaming) {
                            val snapshot = StreamingMarkdownTokenizer().update(body).copy(blocks = emptyList(),
                                tail = body, tailStart = 0, visibleEnd = body.length)
                            renderStreamingMarkdown(view, snapshot, width, Color.BLACK, Color.BLUE)
                        } else renderMarkdown(view, body, width, Color.BLACK, Color.BLUE)
                        val rendered = spans(view)
                        assertTrue("All formulas must render", rendered.size >= 3)
                        assertTrue(rendered.first().drawable.destination.contains("e^{-j2\\pi n t/T_s}"))
                        for (span in rendered) {
                            assertFalse("Exponential must never become an inequality", span.drawable.destination.contains("\\ne"))
                            val text = view.text as Spanned
                            assertEquals(span.drawable.destination.trim(),
                                selectedMarkdownText(text, text.getSpanStart(span), text.getSpanEnd(span)).trim())
                            assertSpanDraws(view, span, width)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun symbolRecoveryScreenshotRendersLatinUInAllThreeRows() {
        val formulas = listOf("u_1=-1+2=1,", "u_2=1+0=1,", "u_3=1-2=-1.")
        val body = "依次得到\n\n" + formulas.joinToString("\n\n") { "$$\n$it\n$$" }
        val raw = buildJsonObject { put("reply", body) }.toString()
        val decoder = IncrementalReplyDecoder()
        val streamed = buildString { for (char in raw) append(decoder.append(char.toString())) }

        val savedView = newView()
        renderMarkdown(savedView, ReplyParser.parse(raw).reply, 900, Color.BLACK, Color.BLUE)
        val streamingView = newView()
        renderStreamingMarkdown(
            streamingView, StreamingMarkdownTokenizer().document(streamed), 900, Color.BLACK, Color.BLUE,
        )

        for (view in listOf(savedView, streamingView)) {
            val rendered = spans(view)
            assertEquals(formulas, rendered.map { it.drawable.destination.trim() })
            rendered.forEach { assertSpanDraws(view, it, 900) }
        }
    }

    @Test
    fun `wide polynomial rejoins continuation terms with real TeX widths and rewraps when narrowed`() {
        val formula = """\begin{aligned}
            c(x)\bmod g(x)&=c_6(x^2+1)+c_5(x^2+x+1)\\
            &+c_4(x^2+x)+1\\
            &=(c_6+c_5+c_4)x^2\\
            &+(c_5+c_4)x+(c_6+c_5+1).
            \end{aligned}""".trimIndent()
        val view = newView()
        val source = "$$\n$formula\n$$"
        renderMarkdown(view, source, 1600, Color.BLACK, Color.BLUE)
        val wide = spans(view).single()
        assertEquals("Keep two equality steps, with no isolated continuation terms", 1,
            Regex("""\\\\""").findAll(wide.drawable.destination).count())
        assertSpanDraws(view, wide, 1600)
        renderMarkdown(view, source, 320, Color.BLACK, Color.BLUE)
        val narrow = spans(view)
        assertTrue("Narrow display must regain line breaks", narrow.size > 1 ||
            Regex("""\\\\""").findAll(narrow.single().drawable.destination).count() > 1)
        narrow.forEach { assertSpanDraws(view, it, 320) }
    }

    @Test
    fun `failed formula fallback lays out complete TeX including Chinese and the final line`() {
        val latex = "\\unknownMogeCommand{1}+" + "x_{1}+".repeat(30) + probability + "\n判0发1"
        val error = runCatching { JLatexMathDrawable.builder(latex).textSize(22f).build() }.exceptionOrNull()
        assertTrue("Exercise a real TeX parse failure", error is ParseException)
        val fallback = LatexFallbackDrawable(Color.BLACK, 22f, latex, error!!.javaClass.simpleName, maxWidthPx = 280)
        assertEquals(latex, fallback.rawLatex)
        assertEquals(latex, fallback.sourceLayout.text.toString())
        assertTrue(fallback.intrinsicWidth <= 280)
        val layout = fallback.sourceLayout
        assertTrue("Long source must wrap", layout.lineCount > 2)
        assertEquals(latex.length, layout.getLineEnd(layout.lineCount - 1))

        // Draw the actual fallback, cropped to its final CJK line. The title is outside the crop.
        val finalLine = layout.lineCount - 1
        fallback.setBounds(0, 0, fallback.intrinsicWidth, fallback.intrinsicHeight)
        val sourceTop = fallback.intrinsicHeight - layout.height - 10
        val bitmap = Bitmap.createBitmap(fallback.intrinsicWidth, layout.getLineBottom(finalLine) - layout.getLineTop(finalLine),
            Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.translate(0f, -(sourceTop + layout.getLineTop(finalLine)).toFloat())
            fallback.draw(canvas)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            // The gray background has alpha 0x1F; only source ink can exceed it here.
            assertTrue("Complete CJK source must reach Android drawing", pixels.any { it ushr 24 > 0x1F })
        } finally { bitmap.recycle() }
    }

    @Test
    fun `failure diagnostics keep complete original input and attempted TeX beyond old limits`() {
        val original = "${'$'}\\cancel{x}+\\frac12+$probability${'$'}\n" + "原始推导".repeat(500) + "原文末尾"
        val attempted = "\\unknownMogeCommand{1}+" + "x+".repeat(900) + probability
        val entry = formatRenderErrorEntry("LATEX-PIECE:\n$attempted\n---", IllegalArgumentException("parse failed"), original)
        assertTrue(entry.contains("ORIGINAL-MARKDOWN:\n$original\n"))
        assertTrue(entry.contains("LATEX-PIECE:\n$attempted\n---\n"))
        assertTrue(entry.contains("原文末尾"))
        assertFalse("Source must not be replaced by an abbreviated snippet", entry.contains('…'))
    }
}

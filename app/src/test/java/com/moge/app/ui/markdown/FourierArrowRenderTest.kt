package com.moge.app.ui.markdown

import android.app.Application
import android.graphics.Color
import android.text.Spanned
import com.moge.app.core.LatexEngine
import com.moge.app.data.parse.atomicLatexSelectionTokens
import io.noties.markwon.image.AsyncDrawableScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
class FourierArrowRenderTest {
    private val formula = """\operatorname{sinc}^2(Tf)\xleftrightarrow{\mathcal F^{-1}}\frac{1}{T}\left(1-\frac{|\tau|}{T}\right),"""

    @Test fun screenshotFormulaBuildsNativeDrawablesInBothWidths() {
        val context = RuntimeEnvironment.getApplication()
        val continued = formula.replace("\\xleftrightarrow", "\\\n\\xleftrightarrow")
            .replace("}\\frac{1}{T}", "}\\\n\\frac{1}{T}")
        for (width in listOf(320, 900)) {
            for (body in listOf(formula, formula.replace("\\", "\\\\"), continued)) {
                val view = createMarkdownTextView(context, Color.BLACK, Color.BLUE, fontSizePx = 22f)
                val source = "关键是傅里叶变换的尺度因子：\n\n\$\$\n$body\n\$\$\n\n\$\$|\\tau|\\le T.\$\$"
                renderMarkdown(view, source, width, Color.BLACK, Color.BLUE)
                AsyncDrawableScheduler.unschedule(view)
                val text = view.text as Spanned
                val destinations = text.getSpans(0, text.length, BaselineLatexSpan::class.java)
                    .map { it.drawable.destination }
                assertTrue(destinations.toString(), destinations.any { "\\xleftrightarrow" in it })
                assertTrue(destinations.toString(), destinations.any { "\\le T" in it })
                for (destination in destinations) {
                    val drawable = JLatexMathDrawable.builder(destination).textSize(view.textSize).build()
                    assertTrue(drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0)
                }
            }
        }
    }

    @Test fun supportsLongUpperLabelsAndOptionalLowerLabels() {
        LatexEngine.init(RuntimeEnvironment.getApplication())
        val short = JLatexMathDrawable.builder("""\xleftrightarrow{a}""").textSize(32f).build()
        val long = JLatexMathDrawable.builder("""\xleftrightarrow{\mathrm{Fourier\ transform}}""").textSize(32f).build()
        val both = JLatexMathDrawable.builder("""\xleftrightarrow[\mathcal F]{\mathcal F^{-1}}""").textSize(32f).build()
        val upper = JLatexMathDrawable.builder("""\xleftrightarrow{\mathcal F^{-1}}""").textSize(32f).build()
        assertTrue(long.intrinsicWidth > short.intrinsicWidth)
        assertTrue(both.intrinsicHeight > upper.intrinsicHeight)
        val annotated = """\xleftrightarrow [\mathcal F]{\mathcal F^{-1}}"""
        val source = "a$annotated b"
        val tokens = atomicLatexSelectionTokens(source)
        assertEquals(annotated, source.substring(tokens[1].start, tokens[1].end))
    }

    @Test fun doubleArrowsGrowForEitherLabelAndKeepOptionalArgumentsTogether() {
        LatexEngine.init(RuntimeEnvironment.getApplication())
        fun draw(source: String) = JLatexMathDrawable.builder(source).textSize(32f).build()
        for (arrow in listOf("\\xRightarrow", "\\xLeftarrow", "\\xLeftrightarrow")) {
            val short = draw("$arrow{a}")
            val long = draw("$arrow{a+b+c+d+e}")
            val both = draw("$arrow[a+b+c+d+e]{a}")
            assertTrue(long.intrinsicWidth > short.intrinsicWidth)
            assertTrue(both.intrinsicWidth > short.intrinsicWidth)
            assertTrue(both.intrinsicHeight > short.intrinsicHeight)
            val annotated = "$arrow [b]{a}"
            val source = "A$annotated B"
            val token = atomicLatexSelectionTokens(source)[1]
            assertEquals(annotated, source.substring(token.start, token.end))
        }
    }
}

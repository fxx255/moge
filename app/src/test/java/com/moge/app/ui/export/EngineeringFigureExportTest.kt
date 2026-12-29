package com.moge.app.ui.export

import android.app.Application
import android.graphics.BitmapFactory
import com.moge.app.core.LatexEngine
import com.moge.app.data.figure.FigurePathResolver
import com.moge.app.data.figure.PlotImageStore
import com.moge.app.data.llm.tools.FigureToolCatalog
import com.moge.app.data.parse.ReplyParser
import com.moge.app.data.prefs.ExportPaperPreferences
import com.moge.app.data.prefs.ThemeStyle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "zh-rCN-w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EngineeringFigureExportTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        LatexEngine.init(context)
    }
    @After fun reset() { Dispatchers.resetMain() }

    @Test fun themeExportRebuildsMissingChartsFromTheirLedgersAlongsideAlignedMath() = runTest {
        val store = PlotImageStore(context)
        val paths = listOf("poleZero", "bode", "timing").map { kind ->
            val source = FigureToolCatalog.guide(kind).lineSequence().first { it.startsWith('{') }
            val spec = ReplyParser.parse(source).plots.single()
            requireNotNull(store.render(spec, false))
        }
        // Model output and the cache should not be needed once the spec is stored.
        assertTrue(store.clearPngs() > 0)
        val requested = mutableListOf<Pair<String, Boolean>>()
        val resolver = FigurePathResolver { path, paper ->
            requested += path to paper.dark
            store.resolve(path, paper)
        }
        val content = AnswerExportContent(
            title = "信号与系统 · 读图练习",
            questionText = "如何读出离散系统的收敛域、一阶低通的转折频率和寄存器的采样时刻？",
            answerText = """
                ### 1. 零极点
                两个极点的模均为 \(0.5\)，绿色区域表示 \(|z|>0.5\)。

                [[FIGURE:1]]

                ### 2. 波特图
                $$
                \begin{aligned}
                H(j\omega)&=\frac{10}{1+j\omega/10}\\
                20\log_{10}|H|&=20-10\log_{10}(1+(\omega/10)^2)
                \end{aligned}
                $$

                在 \(\omega=10\) rad/s 处，幅值为 \(16.99\) dB，相位为 \(-45^\circ\)。

                [[FIGURE:2]]

                ### 3. 时序波形
                在标出的上升沿，时刻为 \(t_1=3\times5=15\) ns，使能有效，总线数据为 0x2A。

                [[FIGURE:3]]
            """.trimIndent(),
            figurePaths = paths,
        )
        val design = exportPaperDesign(context, ThemeStyle.FRAME, ExportPaperPreferences(night = true))
        val result = renderAnswerExport(context, content, ExportChoice.FULL, resolver, design = design) {}
        try {
            assertTrue(result.warnings.toString(), result.warnings.isEmpty())
            assertEquals(paths.map { it to true }, requested)
            val page = result.pages.single()
            val image = requireNotNull(BitmapFactory.decodeFile(page.path, BitmapFactory.Options().apply { inSampleSize = 4 }))
            try {
                assertEquals(ExportLimits.WIDTH / 4, image.width)
                assertTrue(image.height > 1200)
                val chart = checkNotNull(design).surface
                assertEquals(0xFF0F2039.toInt(), chart)
                val rows = (0 until image.height).count { y -> image.getPixel(image.width / 2, y) == chart }
                assertTrue("missing chart backgrounds: $rows", rows > 380)
            } finally { image.recycle() }
            val folder = File("build/ui-preview/engineering").apply { mkdirs() }
            page.copyTo(File(folder, "study-sheet.png"), overwrite = true)
        } finally { result.files.close(force = true) }
    }
}

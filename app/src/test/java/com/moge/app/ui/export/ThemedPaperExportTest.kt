package com.moge.app.ui.export

import android.app.Application
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.moge.app.core.LatexEngine
import com.moge.app.data.prefs.ExportPaperPreferences
import com.moge.app.data.prefs.ExportPaperTheme
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.ui.markdown.FigurePathResolver
import com.moge.app.ui.theme.appTypeface
import com.moge.app.ui.theme.worldPalette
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
@Config(sdk = [33], application = Application::class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemedPaperExportTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val output = File("build/ui-preview/exports").apply { mkdirs() }
    private val sample = AnswerExportContent("抛物线与直线的交点",
        "设抛物线 \$y=x^2\$，直线 \$y=x+2\$，求两条曲线的交点。",
        finalAnswer = "交点为 \$A(-1,1)\$ 和 \$B(2,4)\$。",
        answerText = "联立方程，消去纵坐标，整理并因式分解：\n\n" +
            "\$\$x^2-x-2=(x+1)(x-2)=0\$\$\n\n" +
            "将两个根分别代回直线方程，得到下表。\n\n" +
            "| 交点 | 横坐标 | 纵坐标 |\n| --- | --- | --- |\n| A | −1 | 1 |\n| B | 2 | 4 |")

    @Before fun prepare() {
        Dispatchers.setMain(StandardTestDispatcher())
        LatexEngine.init(context)
    }

    @After fun reset() { Dispatchers.resetMain() }

    @Test fun garden() = checkWorld(ThemeStyle.PLAIN_PAPER)
    @Test fun orbit() = checkWorld(ThemeStyle.FRAME)
    @Test fun port() = checkWorld(ThemeStyle.KEYIN)
    @Test fun form() = checkWorld(ThemeStyle.VERMILION)
    @Test fun tide() = checkWorld(ThemeStyle.INDIGO)

    private fun checkWorld(theme: ThemeStyle) = runTest {
        val world = checkNotNull(worldPalette(theme, false, false).world)
        val font = appTypeface(context, world.font)
        for (night in listOf(false, true)) {
            val design = checkNotNull(exportPaperDesign(context, theme, ExportPaperPreferences(night = night)))
            assertTrue(ColorUtils.calculateContrast(design.ink, design.surface) >= 7.0)
            assertTrue(ColorUtils.calculateContrast(design.ink, design.tableHead) >= 4.5)
            assertTrue(ColorUtils.calculateContrast(design.headingInk, design.surface) >= 4.5)
            val result = renderAnswerExport(context, sample, ExportChoice.FULL, FigurePathResolver { _, _ -> null },
                bodyTypeface = font, design = design) {}
            try {
                assertTrue(result.warnings.toString(), result.warnings.isEmpty())
                val name = if (night) "night" else "day"
                val png = result.pages.single().copyTo(File(output, "$theme-$name.png"), overwrite = true)
                val image = BitmapFactory.decodeFile(png.path)
                try {
                    assertEquals(ExportLimits.WIDTH, image.width)
                    assertTrue(image.height > ExportLimits.RENDER_BAND_HEIGHT * 3)
                    val pixel = image.getPixel(4, 4)
                    assertEquals(night, ColorUtils.calculateLuminance(pixel) < .5)
                } finally { image.recycle() }
            } finally { result.files.close(force = true) }
        }
    }

    @Test fun gridIsOriginalAndPlainWhiteHasNoDecorationsEvenFromNightThemes() = runTest {
        for (style in ThemeStyle.entries) {
            assertNull(exportPaperDesign(context, style, ExportPaperPreferences(ExportPaperTheme.CLASSIC_GRID, true)))
        }
        assertNull(exportPaperDesign(context, ThemeStyle.DEFAULT, ExportPaperPreferences(night = true)))
        for (theme in listOf(ExportPaperTheme.CLASSIC_GRID, ExportPaperTheme.CLEAN_WHITE)) {
            val design = exportPaperDesign(context, ThemeStyle.FRAME, ExportPaperPreferences(theme, night = true))
            val result = renderAnswerExport(context, sample, ExportChoice.FULL,
                FigurePathResolver { _, _ -> null }, design = design) {}
            try {
                val png = result.pages.single().copyTo(File(output, "$theme.png"), overwrite = true)
                val image = BitmapFactory.decodeFile(png.path)
                try {
                    val x = ExportLimits.MARGIN - 28 * ExportLimits.SCALE
                    val y = 42 * ExportLimits.SCALE
                    val expected = if (theme == ExportPaperTheme.CLEAN_WHITE) Color.WHITE else EXPORT_MARGIN
                    assertEquals(expected, image.getPixel(x, y))
                } finally { image.recycle() }
            } finally { result.files.close(force = true) }
        }
    }

    @Test fun generatedFiguresRespectTheExplicitNightSwitch() = runTest {
        var dark: Boolean? = null
        val design = exportPaperDesign(context, ThemeStyle.INDIGO, ExportPaperPreferences(night = true))
        val result = renderAnswerExport(context,
            AnswerExportContent("", "", answerText = "读图", figurePaths = listOf("x.png")), ExportChoice.FULL,
            FigurePathResolver { _, paper -> dark = paper.dark; null }, design = design) {}
        try {
            assertEquals(true, dark)
            assertTrue(result.warnings.isNotEmpty())
        } finally { result.files.close(force = true) }
    }
}

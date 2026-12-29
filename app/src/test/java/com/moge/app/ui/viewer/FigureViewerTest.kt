package com.moge.app.ui.viewer

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.moge.app.data.figure.DiagramImageStore
import com.moge.app.data.figure.PlotImageStore
import com.moge.app.data.figure.StoredFigureResolver
import com.moge.app.data.image.GalleryTestProvider
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.data.prefs.Appearance
import com.moge.app.data.prefs.ThemeContrast
import com.moge.app.data.prefs.ThemePreferences
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.domain.diagram.DiagramNode
import com.moge.app.domain.diagram.DiagramNodeShape
import com.moge.app.domain.diagram.DiagramSpec
import com.moge.app.domain.plot.Axis
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.Series
import com.moge.app.domain.plot.ShadeRegion
import com.moge.app.ui.figure.DiagramRenderer
import com.moge.app.ui.figure.PlotBitmapRenderer
import com.moge.app.ui.figure.plotScene
import com.moge.app.ui.markdown.FigureImageCache
import com.moge.app.ui.markdown.FigureImageKey
import com.moge.app.ui.markdown.InlineFigure
import com.moge.app.ui.markdown.LocalFigurePathResolver
import com.moge.app.ui.photo.PhotoEdits
import com.moge.app.ui.photo.ThumbnailCache
import com.moge.app.ui.theme.LocalThemePreferences
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.appearancePalette
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FigureViewerTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var plots: PlotImageStore
    private lateinit var store: StoredFigureResolver
    private lateinit var media: GalleryTestProvider
    private val spec = PlotSpec("直线与抛物线围成的区域", Axis("x", min = -.5, max = 2.5), Axis("y"),
        series = listOf(Series(label = "y = x²", expr = "x^2"),
            Series(label = "y = 2x", expr = "2*x", style = "dashed", colorIndex = 5),
            Series(label = "交点", points = listOf(0.0 to 0.0, 2.0 to 4.0), style = "marker", colorIndex = 4)),
        shades = listOf(ShadeRegion(0.0, 2.0, "2*x", "x^2", colorIndex = 2)), legend = true)
    private lateinit var path: String

    @Before fun setup() {
        plots = PlotImageStore(context)
        store = StoredFigureResolver(plots, DiagramImageStore(context))
        media = GalleryTestProvider(context)
        ShadowContentResolver.registerProviderInternal("media", media)
        path = checkNotNull(plots.render(spec, true))
    }

    private fun show(fontScale: Float = 1f, paths: List<String> = listOf(path), index: Int = 0) {
        compose.setContent {
            CompositionLocalProvider(LocalFigurePathResolver provides store,
                LocalThemePreferences provides ThemePreferences(ThemeStyle.FRAME)) {
                MogeTheme(Appearance.CHALK) {
                    val density = LocalDensity.current.density
                    CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                        PhotoViewer(paths, index, {}, generated = true)
                    }
                }
            }
        }
        waitFor(hasContentDescription("图片 " + (index + 1) + "，共 " + paths.size + " 张"))
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.runOnIdle {
            val root = checkNotNull(ShadowDialog.getLatestDialog().window).decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            try {
                root.draw(Canvas(image))
                val target = File("build/ui-preview/viewer/$name.png")
                target.parentFile?.mkdirs()
                target.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally { image.recycle() }
        }
    }

    @Test fun liveAndCachedDrawingsUseTheSamePaperAcrossEveryAppearance() {
        val diagram = DiagramSpec("采样", nodes = listOf(DiagramNode("a", "LPF", DiagramNodeShape.BLOCK)))
        val original = checkNotNull(DiagramImageStore(context).render(diagram, false))
        val variants = mutableSetOf<String>()
        val output = File("build/ui-preview/figure-paper").apply { mkdirs() }
        for (style in ThemeStyle.entries) for (dark in listOf(false, true)) {
            val palette = appearancePalette(style, dark, false)
            val paper = palette.figurePaper(false)
            val expected = palette.colors.surface.toArgb()
            val theme = PlotBitmapRenderer.Theme.forPaper(paper)
            assertEquals(expected, plotScene(spec, 720, 2f, theme).background)
            assertEquals(expected, DiagramRenderer.scene(diagram, paper).background)
            for (source in listOf(path, original)) {
                val variant = checkNotNull(store.resolve(source, paper))
                assertTrue(variants.add(variant))
                assertEquals(store.readSpec(source), store.readSpec(variant))
                val image = checkNotNull(BitmapFactory.decodeFile(variant))
                try { assertEquals(expected, image.getPixel(0, 0)) }
                finally { image.recycle() }
                if (source == path) File(variant).copyTo(File(output, style.name + "-" + dark + ".png"), overwrite = true)
            }
        }
        assertEquals(1, plots.dir().listFiles()!!.count { it.extension == "json" })
    }

    @Test fun darkToDarkThemeSwitchDoesNotReuseStaleInlineColors() {
        var style by mutableStateOf(ThemeStyle.FRAME)
        var displayed: ThemeStyle? = null
        val revision = PhotoEdits.revision.value
        try {
            compose.setContent {
                val current = style
                CompositionLocalProvider(LocalFigurePathResolver provides store, LocalThemePreferences provides
                    ThemePreferences(current, ThemeContrast.ENHANCED)) {
                    MogeTheme(Appearance.CHALK) {
                        InlineFigure(path, {}, onDisplayed = { displayed = current })
                    }
                }
            }
            for (next in listOf(ThemeStyle.FRAME, ThemeStyle.KEYIN, ThemeStyle.FRAME)) {
                if (style != next) compose.runOnIdle { displayed = null; style = next }
                compose.waitUntil(10_000) { compose.runOnIdle { displayed == next } }
                val expected = appearancePalette(next, true, true).figurePaper(true)
                val key = FigureImageKey(path, expected, revision, store)
                assertEquals(expected.background, checkNotNull(FigureImageCache.peek(key)).bitmap.getPixel(0, 0))
            }
        } finally { FigureImageCache.clear(); ThumbnailCache.clear() }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun assertToolbarOnly() {
        val bounds = compose.onNodeWithTag("photo-viewer").fetchSemanticsNode().boundsInRoot
        val save = compose.onNodeWithContentDescription("保存到相册").assertIsEnabled().assertIsDisplayed()
            .assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
            .fetchSemanticsNode().boundsInRoot
        val share = compose.onNodeWithContentDescription("分享").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(save.top < bounds.top + 48 && save.right > bounds.right - 24)
        assertTrue("Save must be right of share: $save, $share", save.left >= share.right)
        for (text in listOf("微调参数", "白底", "黑板底", "保存单图")) {
            compose.onNodeWithText(text).assertDoesNotExist()
        }
        compose.onNodeWithTag("figure-editor").assertDoesNotExist()
    }

    @Test fun openingAnOldChalkChartUsesOrbitAndSavesTheSamePaperAtPrintResolution() {
        show()
        assertToolbarOnly()
        capture("orbit")
        val page = compose.onNodeWithContentDescription("图片 1，共 1 张")
        val before = page.fetchSemanticsNode().boundsInRoot
        compose.onNodeWithContentDescription("保存到相册").performClick()
        compose.waitUntil(15_000) { media.rows.values.singleOrNull()?.length()?.let { it > 0 } == true }
        waitFor(hasContentDescription("保存到相册") and isEnabled())
        val image = checkNotNull(BitmapFactory.decodeFile(media.rows.values.single().path))
        try {
            assertEquals(2400, image.width)
            assertEquals(0xFF0F2039.toInt(), image.getPixel(0, 0))
        } finally { image.recycle() }
        assertEquals(ReplyFigure.Plot(spec), store.readSpec(path))
        assertEquals(before, page.fetchSemanticsNode().boundsInRoot)
    }

    @Test @Config(qualifiers = "w740dp-h320dp-land-mdpi")
    fun landscapeLeavesTheWholeAreaBelowTheToolbarForTheChart() {
        show()
        assertToolbarOnly()
        val viewer = compose.onNodeWithTag("photo-viewer").fetchSemanticsNode().boundsInRoot
        val chart = compose.onNodeWithContentDescription("图片 1，共 1 张").fetchSemanticsNode().boundsInRoot
        assertTrue(chart.height >= viewer.height - 96)
        capture("orbit-landscape")
    }

    @Test fun reopeningAndPagingBetweenAChartAndAnOldBitmapKeepsTheSameToolbar() {
        val photo = File(context.cacheDir, "legacy.png")
        File(path).copyTo(photo, overwrite = true)
        var visible by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalFigurePathResolver provides store) {
                MogeTheme {
                    if (visible) PhotoViewer(listOf(path, photo.path), 0, { visible = false },
                        generated = true)
                }
            }
        }
        repeat(3) {
            compose.runOnIdle { visible = true }
            waitFor(hasContentDescription("图片 1，共 2 张"))
            assertToolbarOnly()
            compose.onNodeWithContentDescription("图片 1，共 2 张").performTouchInput { swipeLeft() }
            waitFor(hasText("2 / 2"))
            waitFor(hasContentDescription("保存到相册") and isEnabled())
            assertToolbarOnly()
            compose.onNodeWithContentDescription("关闭").performClick()
            compose.onNodeWithTag("photo-viewer").assertDoesNotExist()
        }
        assertEquals(ReplyFigure.Plot(spec), store.readSpec(path))
    }

    @Test fun bitmapWithoutLedgerIsSavedWithoutRecoloringOrResampling() {
        val file = File(context.cacheDir, "imported.png")
        File(path).copyTo(file, overwrite = true)
        show(paths = listOf(file.path))
        assertToolbarOnly()
        compose.onNodeWithContentDescription("保存到相册").performClick()
        compose.waitUntil(15_000) { media.rows.values.singleOrNull()?.length() == file.length() }
        assertArrayEquals(file.readBytes(), media.rows.values.single().readBytes())
    }

    @Test @Config(qualifiers = "w320dp-h640dp-mdpi")
    fun narrowScreenWithLargeLabelsKeepsBothIconsInView() {
        show(fontScale = 1.5f, paths = listOf(path, path), index = 1)
        assertToolbarOnly()
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
        capture("orbit-large-text")
    }
}

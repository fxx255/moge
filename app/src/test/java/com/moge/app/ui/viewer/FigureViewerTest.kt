package com.moge.app.ui.viewer

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import com.moge.app.data.db.*
import com.moge.app.data.figure.DiagramImageStore
import com.moge.app.data.figure.PlotImageStore
import com.moge.app.data.figure.StoredFigureResolver
import com.moge.app.data.image.GalleryTestProvider
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.domain.plot.Axis
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.Series
import com.moge.app.domain.plot.TimingSignal
import com.moge.app.domain.plot.TimingSpec
import com.moge.app.ui.figure.PlotBitmapRenderer
import com.moge.app.ui.markdown.LocalFigurePathResolver
import com.moge.app.ui.theme.MogeTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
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
    private lateinit var db: MogeDatabase
    private lateinit var plots: PlotImageStore
    private lateinit var store: StoredFigureResolver
    private lateinit var model: FigureViewerViewModel
    private lateinit var media: GalleryTestProvider
    private val owner = FigureOwner.Answer("answer")
    private val spec = PlotSpec("函数与交点", Axis("x", min = -3.0, max = 3.0), Axis("y"),
        series = listOf(Series(label = "y = x²", expr = "x^2"),
            Series(label = "y = x + 2", expr = "x+2", colorIndex = 1)), legend = true)
    private lateinit var path: String

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MogeDatabase::class.java).allowMainThreadQueries().build()
        plots = PlotImageStore(context)
        store = StoredFigureResolver(plots, DiagramImageStore(context))
        model = FigureViewerViewModel(store, FigureRevisionRepository(db.conversationDao(), db.notebookDao(), Dispatchers.IO))
        media = GalleryTestProvider(context)
        ShadowContentResolver.registerProviderInternal("media", media)
        path = checkNotNull(plots.render(spec, false))
        db.conversationDao().insertConversation(ConversationEntity("c", "绘图"))
        db.requestDao().insertMessage(MessageEntity("answer", "c", "assistant", "如图",
            imagePaths = RequestRepository.encodePathList(listOf(path, "", path))))
    }
    @After fun close() = db.close()

    private fun show(fontScale: Float = 1f) {
        compose.setContent {
            CompositionLocalProvider(LocalFigurePathResolver provides store) {
                MogeTheme {
                    val density = LocalDensity.current.density
                    CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                        PhotoViewer(listOf(path, path), 1, {}, figureOwner = owner, figures = model)
                    }
                }
            }
        }
        waitFor(hasText("微调参数") and isEnabled())
        waitFor(hasContentDescription("图片 2，共 2 张"))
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

    private fun persisted() = runBlocking {
        RequestRepository.decodePathListStrict(checkNotNull(db.conversationDao().getMessage("answer")).imagePaths)
    }

    @Test fun quickAndRawModesKeepChangesUntilSuccessfulLocalApply() {
        show()
        capture("01-chart")
        compose.onNodeWithText("微调参数").performClick()
        capture("02-quick")
        compose.onNodeWithTag("figure-title").performTextReplacement("局部放大")
        compose.onNodeWithTag("xMin").performTextReplacement("7")
        compose.onNodeWithText("应用并重绘").performClick()
        waitFor(hasText("检查标题和范围", substring = true))
        assertEquals(listOf(path, "", path), persisted())
        compose.onNodeWithTag("xMin").performTextReplacement("-1")
        compose.onNodeWithText("JSON").performClick()
        waitFor(hasTestTag("figure-json"))
        compose.onNodeWithTag("figure-json").assertTextContains("局部放大", substring = true)
        capture("03-source")
        compose.onNodeWithText("基础").performClick()
        waitFor(hasTestTag("figure-title"))
        compose.onNodeWithTag("figure-title").assertTextContains("局部放大")
        compose.onNodeWithText("应用并重绘").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("figure-editor").fetchSemanticsNodes().isEmpty() }
        waitFor(hasText("微调参数") and isEnabled())
        val result = persisted()
        assertEquals(listOf(path, ""), result.take(2))
        assertNotEquals(path, result.last())
        assertEquals(ReplyFigure.Plot(spec), store.readSpec(path))
        val replacement = store.readSpec(result.last()) as ReplyFigure.Plot
        assertEquals("局部放大", replacement.spec.title)
        assertEquals(-1.0, replacement.spec.x.min!!, 0.0)
        plots.clearPngs()
        assertTrue(File(requireNotNull(store.resolve(result.last(), true))).length() > 0L)
        assertTrue(File(requireNotNull(store.resolve(path, false))).length() > 0L)
    }

    @Test fun exportUsesChosenPaperAtPrintResolutionWithoutEditingTheAnswer() {
        show()
        compose.onNodeWithText("黑板底").performClick().assertIsSelected()
        val before = compose.onNodeWithContentDescription("图片 2，共 2 张").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("保存单图").performClick()
        compose.waitUntil(10_000) { media.rows.values.singleOrNull()?.length()?.let { it > 0 } == true }
        waitFor(hasText("保存单图") and isEnabled())
        val image = checkNotNull(BitmapFactory.decodeFile(media.rows.values.single().path))
        try {
            assertEquals(2400, image.width)
            assertEquals(PlotBitmapRenderer.Theme.DARK.background, image.getPixel(0, 0))
        } finally { image.recycle() }
        assertEquals(listOf(path, "", path), persisted())
        assertEquals(before, compose.onNodeWithContentDescription("图片 2，共 2 张").fetchSemanticsNode().boundsInRoot)
        capture("04-saved")
    }

    @Test
    @Config(qualifiers = "w740dp-h320dp-land-mdpi")
    fun shortLandscapeCanScrollToBothAxisPairsAndStillReachApply() {
        show()
        capture("05-landscape")
        compose.onNodeWithText("微调参数").performClick()
        compose.onNodeWithTag("yMin").performScrollTo().assertIsDisplayed().performTextReplacement("-2")
        compose.onNodeWithTag("yMax").performScrollTo().assertIsDisplayed().performTextReplacement("6")
        capture("06-short-editor")
        compose.onNodeWithText("应用并重绘").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("figure-editor").fetchSemanticsNodes().isEmpty() }
        val result = store.readSpec(persisted().last()) as ReplyFigure.Plot
        assertEquals(-2.0, result.spec.y.min!!, 0.0)
        assertEquals(6.0, result.spec.y.max!!, 0.0)
    }

    @Test fun reopeningAndPagingBetweenAnInstantLedgerHitAndAPhotoRefreshesActions() {
        val photo = File(context.cacheDir, "legacy.png")
        File(path).copyTo(photo, overwrite = true)
        var visible by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalFigurePathResolver provides store) {
                MogeTheme {
                    if (visible) PhotoViewer(listOf(path, photo.path), 0, { visible = false },
                        figureOwner = owner, figures = model)
                }
            }
        }
        repeat(3) {
            compose.runOnIdle { visible = true }
            waitFor(hasText("微调参数") and isEnabled())
            waitFor(hasContentDescription("图片 1，共 2 张"))
            compose.onNodeWithText("保存单图").assertIsEnabled()
            compose.onNodeWithContentDescription("图片 1，共 2 张").performTouchInput { swipeLeft() }
            waitFor(hasText("2 / 2"))
            waitFor(hasContentDescription("保存到相册") and isEnabled())
            compose.onNodeWithText("微调参数").assertDoesNotExist()
            compose.onNodeWithContentDescription("关闭").performClick()
            compose.onNodeWithTag("photo-viewer").assertDoesNotExist()
        }
        assertEquals(listOf(path, "", path), persisted())
    }

    @Test fun imageWithoutLedgerRemainsViewableAndNeverShowsEditorControls() {
        val file = File(context.cacheDir, "imported.png")
        File(path).copyTo(file, overwrite = true)
        compose.setContent {
            CompositionLocalProvider(LocalFigurePathResolver provides store) {
                MogeTheme { PhotoViewer(listOf(file.path), 0, {}, figureOwner = owner, figures = model) }
            }
        }
        waitFor(hasContentDescription("图片 1，共 1 张"))
        compose.onNodeWithText("微调参数").assertDoesNotExist()
        compose.onNodeWithText("保存单图").assertDoesNotExist()
        compose.onNodeWithText("白底").assertDoesNotExist()
        assertEquals(listOf(path, "", path), persisted())
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi")
    fun smallScreenWithLargeLabelsKeepsBothActionsInView() {
        show(fontScale = 1.5f)
        val root = compose.onNodeWithTag("photo-viewer").fetchSemanticsNode().boundsInRoot
        for (action in listOf("白底", "黑板底", "微调参数", "保存单图")) {
            val node = compose.onNodeWithText(action).assertIsDisplayed().fetchSemanticsNode()
            assertTrue(action, node.positionInRoot.x >= root.left)
            assertTrue(action, node.positionInRoot.x + node.size.width <= root.right)
        }
        capture("07-large-text")
    }

    @Test
    @Config(qualifiers = "w640dp-h200dp-land-mdpi")
    fun editorFitsTheSpaceLeftByALandscapeKeyboard() {
        compose.setContent {
            MogeTheme {
                FigureEditorDialog(ReplyFigure.Plot(spec), {}) { fail("No incomplete range may be committed") }
            }
        }
        compose.onNodeWithTag("yMin").performScrollTo().assertIsDisplayed().performTextReplacement("1")
        compose.onNodeWithText("应用并重绘").performScrollTo().assertIsDisplayed().performClick()
        waitFor(hasText("检查标题和范围", substring = true))
        compose.onNodeWithText("检查标题和范围", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭").performScrollTo().assertIsDisplayed()
    }

    @Test fun timingQuickEditValidatesStepAndRoundTripsThroughJson() {
        val timing = TimingSpec(5.0, "ns", listOf(TimingSignal("CLK", "0101")))
        val source = ReplyFigure.Plot(PlotSpec(title = "采样时钟", timing = timing))
        var applied: ReplyFigure? = null
        compose.setContent {
            MogeTheme { FigureEditorDialog(source, {}) { applied = it } }
        }
        compose.onNodeWithTag("xMin").assertDoesNotExist()
        compose.onNodeWithTag("figure-step").performTextReplacement("-1")
        compose.onNodeWithText("应用并重绘").performClick()
        waitFor(hasText("时间步长", substring = true))
        assertNull(applied)
        compose.onNodeWithTag("figure-step").performTextReplacement("2.5")
        compose.onNodeWithText("JSON").performClick()
        waitFor(hasTestTag("figure-json"))
        compose.onNodeWithTag("figure-json").assertTextContains("2.5", substring = true)
        compose.onNodeWithText("基础").performClick()
        waitFor(hasTestTag("figure-step"))
        capture("08-timing")
        compose.onNodeWithText("应用并重绘").performClick()
        compose.waitUntil(10_000) { applied != null }
        assertEquals(ReplyFigure.Plot(source.spec.copy(timing = timing.copy(step = 2.5))), applied)
    }

    @Test fun staleEditsAreRejectedAndTheJsonDraftIsNotLost() {
        show()
        compose.onNodeWithText("微调参数").performClick()
        compose.onNodeWithText("JSON").performClick()
        waitFor(hasTestTag("figure-json"))
        compose.onNodeWithTag("figure-json").performTextReplacement("{")
        compose.onNodeWithText("应用并重绘").performClick()
        waitFor(hasText("图表规格无效", substring = true))
        compose.onNodeWithTag("figure-json").assertTextContains("{")
        compose.onNodeWithText("还原").performClick()
        compose.onNodeWithTag("figure-title").performTextReplacement("暂存")
        runBlocking { db.conversationDao().deleteConversations(listOf("c")) }
        compose.onNodeWithText("应用并重绘").performClick()
        waitFor(hasText("无法重绘", substring = true))
        compose.onNodeWithTag("figure-title").assertTextContains("暂存")
        assertEquals(ReplyFigure.Plot(spec), store.readSpec(path))
    }
}

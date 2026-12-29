package com.moge.app.ui.markdown

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.moge.app.data.parse.LiveFigureDraft
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.data.parse.previewModel
import com.moge.app.data.prefs.ThemeContrast
import com.moge.app.data.prefs.ThemePreferences
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.ui.figure.PlotBitmapRenderer
import com.moge.app.ui.solve.AnswerSheet
import com.moge.app.ui.solve.AnswerState
import com.moge.app.ui.solve.SolveItem
import com.moge.app.ui.theme.LocalThemePreferences
import com.moge.app.ui.theme.LocalPaperMotionEnabled
import com.moge.app.ui.theme.MogeTheme
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveFigureComposeTest {
    @get:Rule val compose = createComposeRule()
    private val first = LiveFigureDraft(1, "plot", Json.parseToJsonElement(
        """{"x":{"min":-3,"max":3},"y":{"min":-1,"max":9}}""").jsonObject)
    private val last = first.copy(partialSpec = Json.parseToJsonElement(
        """{"x":{"min":-3,"max":3},"y":{"min":-1,"max":9},"series":[{"expr":"x^2"}]}""").jsonObject, completed = true)

    @Test fun beforeAndAfterAnchorUseOneCanvasAndTheSameSlotUntilThePngIsDecoded() {
        val plot = (last.previewModel() as ReplyFigure.Plot).spec
        val bitmap = PlotBitmapRenderer(1f, PlotBitmapRenderer.Theme.LIGHT).render(plot, 600, 396)
        val file = Files.createTempFile("ink", ".png").toFile()
        try { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        finally { bitmap.recycle() }
        val release = CountDownLatch(1)
        val decoding = CountDownLatch(1)
        val resolver = FigurePathResolver { path, _ ->
            decoding.countDown()
            check(release.await(12, TimeUnit.SECONDS))
            path
        }
        var content by mutableStateOf("")
        var active by mutableStateOf(true)
        var draft by mutableStateOf(first)
        var opened: String? = null
        try {
            compose.setContent { MogeTheme {
                CompositionLocalProvider(LocalPaperMotionEnabled provides false, LocalFigurePathResolver provides resolver) {
                    StreamingMarkdownBody(content, active,
                        imagePaths = if (active) emptyList() else listOf(file.absolutePath),
                        liveFigures = if (active) mapOf(1 to draft) else emptyMap(),
                        onImageClick = { paths, index -> opened = paths[index] })
                }
            } }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("live-figure").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithTag("figure-pending-0").assertDoesNotExist()
            val identity = compose.onNodeWithTag("figure-slot-0").fetchSemanticsNode().id
            compose.runOnIdle {
                draft = last
                content = "函数图像如下：\n\n[[FIGURE:1]]\n\n由图可得。"
            }
            compose.mainClock.advanceTimeBy(300)
            compose.onAllNodesWithTag("live-figure").assertCountEquals(1)
            assertEquals(identity, compose.onNodeWithTag("figure-slot-0").fetchSemanticsNode().id)
            compose.runOnIdle { active = false }
            compose.waitForIdle()
            assertTrue(decoding.await(8, TimeUnit.SECONDS))
            compose.onNodeWithTag("live-figure").assertIsDisplayed()
            release.countDown()
            compose.waitUntil(8_000) { compose.onAllNodesWithTag("live-figure").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("图 1").performClick()
            assertEquals(file.absolutePath, opened)
            compose.onAllNodesWithTag("figure-slot-0").assertCountEquals(1)
        } finally {
            release.countDown()
            file.delete()
            FigureImageCache.clear()
        }
    }

    @Test fun foldedAnswerNeverDuplicatesTheLiveFigureAndToleratesAnInvalidUpdate() {
        var draft by mutableStateOf(last)
        compose.setContent {
            MogeTheme {
                CompositionLocalProvider(LocalPaperMotionEnabled provides false) {
                    AnswerSheet(
                        SolveItem.Answer("a", AnswerState.STREAMING, "推导见 [[FIGURE:1]]。",
                            finalAnswer = "结果见 [[FIGURE:1]]。", liveFigures = mapOf(1 to draft)),
                        {}, {}, true, { _, _ -> }, answerFirst = true,
                    )
                }
            }
        }
        fun checkSingle() {
            compose.mainClock.advanceTimeBy(230)
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("live-figure").fetchSemanticsNodes().size == 1 }
            compose.onAllNodesWithTag("figure-slot-0").assertCountEquals(1)
        }
        checkSingle()
        val identity = compose.onNodeWithTag("live-figure").fetchSemanticsNode().id
        compose.runOnIdle { draft = last.copy(partialSpec = Json.parseToJsonElement("""{"series":[{}]}""").jsonObject) }
        checkSingle()
        assertEquals(identity, compose.onNodeWithTag("live-figure").fetchSemanticsNode().id)
        compose.runOnIdle { draft = last }
        compose.onNodeWithText("展开解答").performClick()
        checkSingle()
        compose.onNodeWithText("收起解答").performClick()
        checkSingle()
    }

    @Test fun pendingToolArgumentsUseTheSameThemeIndicatorAsTheAnswer() {
        var theme by mutableStateOf(ThemeStyle.DEFAULT)
        compose.setContent {
            CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(theme)) {
                MogeTheme {
                    CompositionLocalProvider(LocalPaperMotionEnabled provides false) {
                        StreamingFigureSlot(0, path = null, pending = true) {}
                    }
                }
            }
        }
        compose.onNodeWithTag("figure-pending-0").assertIsDisplayed()
        compose.onNodeWithTag("world-progress").assertDoesNotExist()
        for (world in ThemeStyle.entries.drop(1)) {
            compose.runOnIdle { theme = world }
            compose.onNodeWithTag("world-progress").assertIsDisplayed()
        }
    }

    @Test fun enhancedContrastSkipsReplayEvenWhenTheSystemAllowsMotion() {
        val file = Files.createTempFile("ink-high-contrast", ".png").toFile()
        val bitmap = Bitmap.createBitmap(72, 48, Bitmap.Config.ARGB_8888)
        try { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        finally { bitmap.recycle() }
        var displayed = false
        val reads = AtomicInteger()
        val loads = AtomicInteger()
        val resolver = object : FigurePathResolver {
            override fun resolve(storedPath: String, dark: Boolean): String {
                loads.incrementAndGet()
                return storedPath
            }
            override fun readSpec(storedPath: String): ReplyFigure? {
                reads.incrementAndGet()
                return last.previewModel()
            }
        }
        try {
            compose.setContent {
                CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(contrast = ThemeContrast.ENHANCED)) {
                    MogeTheme {
                        CompositionLocalProvider(LocalPaperMotionEnabled provides true, LocalFigurePathResolver provides resolver) {
                            InlineFigure(file.absolutePath, {}, number = 1, onDisplayed = { displayed = true })
                        }
                    }
                }
            }
            // Decoding returns from Dispatchers.IO via Robolectric's paused main
            // looper. Pump it before reading UI state, not just the animation clock.
            compose.waitUntil(10_000) { compose.runOnIdle { displayed } }
            assertEquals("Cold PNG load, no retries", 1, loads.get())
            compose.onNodeWithContentDescription("图 1").assertIsDisplayed()
            assertEquals(0, reads.get())
            compose.onNodeWithTag("live-figure").assertDoesNotExist()
        } finally { file.delete(); FigureImageCache.clear() }
    }

    @Test fun savedSpecReplaysOnceAndNeverDisablesImageInteraction() {
        val file = Files.createTempFile("ink-replay", ".png").toFile()
        val model = last.previewModel() as ReplyFigure.Plot
        val bitmap = PlotBitmapRenderer(1f, PlotBitmapRenderer.Theme.LIGHT).render(model.spec, 600, 396)
        try { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        finally { bitmap.recycle() }
        val resolver = object : FigurePathResolver {
            override fun resolve(storedPath: String, dark: Boolean) = storedPath
            override fun readSpec(storedPath: String) = model
        }
        var clicks = 0
        try {
            compose.mainClock.autoAdvance = false
            compose.setContent { MogeTheme {
                CompositionLocalProvider(LocalPaperMotionEnabled provides true, LocalFigurePathResolver provides resolver) {
                    InlineFigure(file.absolutePath, { clicks++ }, number = 1)
                }
            } }
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeByFrame()
                compose.onAllNodesWithTag("live-figure").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("live-figure").performClick()
            compose.mainClock.advanceTimeBy(750)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("live-figure").assertDoesNotExist()
            compose.onNodeWithContentDescription("图 1").performClick()
            compose.runOnIdle { assertEquals(2, clicks) }
        } finally {
            compose.mainClock.autoAdvance = true
            file.delete()
            FigureImageCache.clear()
        }
    }
}

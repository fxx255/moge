package com.moge.app.ui.markdown

import com.moge.app.imaging.FigurePaper
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.moge.app.core.LatexEngine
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveFigureComposeTest {
    // Plain Application skips MogeApplication.onCreate; plot labels can be the first TeX user.
    @Before fun prepareMath() { LatexEngine.init(RuntimeEnvironment.getApplication()) }

    @get:Rule val compose = createComposeRule()
    private val first = LiveFigureDraft(1, "plot", Json.parseToJsonElement(
        """{"x":{"min":-3,"max":3},"y":{"min":-1,"max":9}}""").jsonObject)
    private val last = first.copy(partialSpec = Json.parseToJsonElement(
        """{"x":{"min":-3,"max":3},"y":{"min":-1,"max":9},"series":[{"expr":"x^2"}]}""").jsonObject, completed = true)

    @Test fun earlyDraftWaitsForVisibleAnchorThenKeepsItsSlotUntilPngIsDecoded() {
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
            for (prefix in listOf("", "函数图像如下：", "函数图像如下：\n\n[[FIGURE:1]")) {
                compose.runOnIdle { content = prefix }
                compose.mainClock.advanceTimeBy(180)
                compose.onNodeWithTag("figure-slot-0").assertDoesNotExist()
                compose.onNodeWithTag("live-figure").assertDoesNotExist()
            }
            compose.runOnIdle { content += "]" }
            compose.mainClock.advanceTimeBy(180)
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

    @Test fun finishedToolsFollowTheVisibleExplanationInsteadOfToolOrderOrSummaryReferences() {
        var text by mutableStateOf("")
        var summary by mutableStateOf("")
        val drafts = mapOf(1 to last, 2 to last.copy(figureId = 2))
        compose.setContent { MogeTheme {
            CompositionLocalProvider(LocalPaperMotionEnabled provides false) {
                AnswerSheet(SolveItem.Answer("a", AnswerState.STREAMING, text,
                    finalAnswer = summary, liveFigures = drafts), {}, {}, true, { _, _ -> })
            }
        } }
        fun update(value: String) {
            compose.runOnIdle { text = value }
            compose.mainClock.advanceTimeBy(180)
        }
        fun expectNoSlots() {
            compose.onNodeWithTag("figure-slot-0").assertDoesNotExist()
            compose.onNodeWithTag("figure-slot-1").assertDoesNotExist()
        }
        compose.onNodeWithText("正在思考…").assertIsDisplayed()
        expectNoSlots()
        update("[[FIGU")
        compose.onNodeWithText("正在思考…").assertIsDisplayed()
        expectNoSlots()

        compose.runOnIdle { summary = "结论见 [[FIGURE:1]]。" }
        update("示例：`[[FIGURE:1]]`\n\n对比 [[FIGURE:2]]，仍在推导")
        expectNoSlots()
        update("$text。\n")
        compose.onNodeWithTag("figure-slot-0").assertDoesNotExist()
        val second = compose.onNodeWithTag("figure-slot-1").fetchSemanticsNode().id
        update(text + "继续推导：**暂未闭合 [[FIGURE:1]]")
        compose.onNodeWithTag("figure-slot-0").assertDoesNotExist()
        update("$text**\n下一步。")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("live-figure").fetchSemanticsNodes().size == 2 }
        assertEquals(second, compose.onNodeWithTag("figure-slot-1").fetchSemanticsNode().id)
        compose.onAllNodesWithTag("figure-slot-0").assertCountEquals(1)
        update("重新开始推导。")
        expectNoSlots()
    }

    @Test fun foldedAnswerKeepsTheProgressHintAndDoesNotBorrowFiguresFromTheExplanation() {
        var summary by mutableStateOf("")
        var text by mutableStateOf("")
        compose.setContent { MogeTheme {
            CompositionLocalProvider(LocalPaperMotionEnabled provides false) {
                AnswerSheet(SolveItem.Answer("a", AnswerState.STREAMING, text, finalAnswer = summary,
                    liveFigures = mapOf(1 to last)), {}, {}, true, { _, _ -> }, answerFirst = true)
            }
        } }
        compose.onNodeWithText("正在生成答案…").assertIsDisplayed()
        compose.onNodeWithTag("figure-slot-0").assertDoesNotExist()
        compose.runOnIdle { summary = "答案为 2。" }
        compose.onNodeWithText("展开解答").performClick()
        compose.onNodeWithText("正在整理完整解答…").assertIsDisplayed()
        compose.onNodeWithTag("figure-slot-0").assertDoesNotExist()
        compose.onNodeWithText("收起解答").performClick()
        compose.runOnIdle { text = "推导如下：\n[[FIGURE:1]]" }
        compose.mainClock.advanceTimeBy(180)
        compose.onNodeWithTag("figure-slot-0").assertDoesNotExist()
        compose.onNodeWithText("展开解答").performClick()
        compose.onAllNodesWithTag("figure-slot-0").assertCountEquals(1)
    }

    @Test fun completionFlushesTheLastAnchorAndAppendsOnlyTheUnreferencedPng() {
        val file = Files.createTempFile("ink-unreferenced", ".png").toFile()
        val bitmap = Bitmap.createBitmap(72, 48, Bitmap.Config.ARGB_8888)
        try { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        finally { bitmap.recycle() }
        var answer by mutableStateOf(SolveItem.Answer("a", AnswerState.STREAMING, "正文还在生成",
            liveFigures = mapOf(2 to last.copy(figureId = 2))))
        var opened: String? = null
        try {
            compose.setContent { MogeTheme {
                CompositionLocalProvider(LocalPaperMotionEnabled provides false) {
                    AnswerSheet(answer, {}, {}, true, { paths, index -> opened = paths[index] })
                }
            } }
            compose.onNodeWithTag("figure-slot-1").assertDoesNotExist()
            compose.runOnIdle {
                answer = SolveItem.Answer("a", AnswerState.COMPLETED, "正文已经完成，见 [[FIGURE:1]]。",
                    figurePaths = listOf("", file.absolutePath))
            }
            compose.waitUntil(8_000) { compose.onAllNodesWithContentDescription("图 2").fetchSemanticsNodes().size == 1 }
            compose.onAllNodesWithTag("figure-slot-0").assertCountEquals(1)
            compose.onAllNodesWithTag("figure-slot-1").assertCountEquals(1)
            compose.onNodeWithTag("figure-pending-0").assertDoesNotExist()
            compose.onNodeWithContentDescription("图 2").performClick()
            assertEquals(file.absolutePath, opened)
        } finally { file.delete(); FigureImageCache.clear() }
    }

    @Test fun foldedAnswerNeverDuplicatesTheLiveFigureAndToleratesAnInvalidUpdate() {
        var draft by mutableStateOf(last)
        compose.setContent {
            MogeTheme {
                CompositionLocalProvider(LocalPaperMotionEnabled provides false) {
                    AnswerSheet(
                        SolveItem.Answer("a", AnswerState.STREAMING, "推导见 [[FIGURE:1]]。\n",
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
            override fun resolve(storedPath: String, paper: FigurePaper): String {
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
            override fun resolve(storedPath: String, paper: FigurePaper) = storedPath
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

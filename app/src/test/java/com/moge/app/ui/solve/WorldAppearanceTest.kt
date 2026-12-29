package com.moge.app.ui.solve

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.descendants
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.moge.app.data.db.ConversationEntity
import com.moge.app.data.db.HistoryEntry
import com.moge.app.data.prefs.Appearance
import com.moge.app.data.prefs.ThemeContrast
import com.moge.app.data.prefs.ThemePreferences
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.domain.ConversationMode
import com.moge.app.ui.components.PaperNavigationLayers
import com.moge.app.ui.history.HistoryContent
import com.moge.app.ui.history.HistoryUiState
import com.moge.app.ui.settings.SettingsSection
import com.moge.app.ui.settings.ThemeStylePicker
import com.moge.app.ui.theme.LocalPaperMotionEnabled
import com.moge.app.ui.theme.LocalThemePreferences
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorldAppearanceTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var root: View

    @Test fun openingsAndReadingUseTheSameInteractiveScaffold() = render("phone", reading = true)

    @Test @Config(qualifiers = "w960dp-h720dp-land-mdpi")
    fun wideOpeningsFitBetweenHeaderAndInput() = render("wide")

    @Test @Config(qualifiers = "w800dp-h1066dp-mdpi")
    fun portraitTabletOpeningsFitBetweenHeaderAndInput() = render("portrait-tablet")

    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun highDensityTabletOpeningsFitBetweenHeaderAndInput() = render("tablet")

    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun tabletTextAndComposerHaveAtLeastTheDefaultWidth() {
        var style by mutableStateOf(ThemeStyle.DEFAULT)
        val question = "题目中的条件。".repeat(30)
        val answer = "这是回答正文。".repeat(24)
        val state = SolveUiState(conversationId = "1", items = listOf(
            SolveItem.Question("q", question, emptyList(), "", true),
            SolveItem.Answer("a", AnswerState.COMPLETED, answer),
        ))
        compose.setContent {
            root = LocalView.current
            CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(style)) {
                MogeTheme(Appearance.PAPER) {
                    ConversationScaffold("宽屏阅读", {}, {}, footer = {
                        FollowUpBar(state, {}, {}, {}, {}, {}, {}, {})
                    }) { padding ->
                        SolveList(state, {}, {}, { _, _ -> }, {}, {}, contentPadding = padding)
                    }
                }
            }
        }
        fun textWidth(text: String) = compose.runOnIdle {
            (root as ViewGroup).descendants.filterIsInstance<TextView>()
                .single { it.text.toString() == text }.width
        }
        fun inputWidth() = compose.onNodeWithTag("conversation-input").fetchSemanticsNode().boundsInRoot.width
        val defaultQuestion = textWidth(question)
        val defaultAnswer = textWidth(answer)
        val defaultInput = inputWidth()
        assertTrue(defaultAnswer > 1100)
        for (theme in ThemeStyle.entries.drop(1)) {
            compose.runOnIdle { style = theme }
            assertTrue("$theme question", textWidth(question) >= defaultQuestion)
            assertTrue("$theme answer", textWidth(answer) >= defaultAnswer)
            assertTrue("$theme input", inputWidth() >= defaultInput)
            capture("tablet-reading-$theme")
        }
    }

    @Test @Config(qualifiers = "w960dp-h720dp-land-mdpi")
    fun openingMotionStaysInTheArtworkAndStopsOnInactivePagesOrDisabledAnimations() {
        var active by mutableStateOf(false)
        var motion by mutableStateOf(true)
        var enhanced by mutableStateOf(false)
        var style by mutableStateOf(ThemeStyle.DEFAULT)
        var appearance by mutableStateOf(Appearance.PAPER)
        compose.setContent {
            root = LocalView.current
            val prefs = if (enhanced) ThemePreferences(style, contrast = ThemeContrast.ENHANCED) else ThemePreferences(style)
            CompositionLocalProvider(LocalThemePreferences provides prefs) {
                MogeTheme(appearance) {
                    CompositionLocalProvider(LocalPaperMotionEnabled provides motion) {
                        Box(Modifier.fillMaxSize()) {
                            WorldOpening(ConversationMode.SOLVE, active = active)
                        }
                    }
                }
            }
        }
        fun pixels(): IntArray {
            compose.mainClock.advanceTimeBy(500)
            return compose.runOnIdle {
                val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                try {
                    root.draw(Canvas(bitmap))
                    IntArray(root.width * root.height).also {
                        bitmap.getPixels(it, 0, root.width, 0, 0, root.width, root.height)
                    }
                } finally { bitmap.recycle() }
            }
        }
        fun checkStill(message: String, change: () -> Unit) {
            compose.mainClock.autoAdvance = true
            compose.runOnIdle(change)
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            assertTrue(message, pixels().contentEquals(pixels()))
        }
        compose.onNodeWithTag("world-opening").assertDoesNotExist()
        for (theme in ThemeStyle.entries.drop(1)) {
            for (day in listOf(Appearance.PAPER, Appearance.CHALK)) {
                compose.mainClock.autoAdvance = true
                compose.runOnIdle { style = theme; appearance = day; active = false; motion = true; enhanced = false }
                compose.onNodeWithTag("world-greeting").assertIsDisplayed()
                compose.mainClock.autoAdvance = false
                compose.runOnUiThread { active = true }
                val first = pixels()
                val second = pixels()
                val label = compose.onNodeWithTag("world-greeting").fetchSemanticsNode().boundsInRoot
                var changes = 0
                var harborSky = 0
                var harborWater = 0
                var movingDials = 0
                for (i in first.indices) {
                    if (first[i] == second[i]) continue
                    changes++
                    val x = i % root.width
                    val y = i / root.width
                    if (x >= label.left && x < label.right && y >= label.top && y < label.bottom) {
                        throw AssertionError("Greeting changed in $theme $day at ($x, $y), bounds $label")
                    }
                    if (theme == ThemeStyle.KEYIN) {
                        if (y > 435) harborWater++ else harborSky++
                    }
                    if (theme == ThemeStyle.FRAME) {
                        val radius = kotlin.math.hypot(x - root.width * .5f, y - root.height * .5f)
                        if (radius in 275f..290f) movingDials++
                    }
                }
                assertTrue("$theme $day has no visible motion", changes > 30)
                if (theme == ThemeStyle.KEYIN) {
                    assertTrue("The moving cloud and sea must both be visible", harborSky > 30 && harborWater > 30)
                }
                if (theme == ThemeStyle.FRAME) assertTrue("Outer dial is static", movingDials > 300)
                checkStill("$theme moved while inactive") { active = false }
                checkStill("$theme ignored reduced motion") { active = true; motion = false }
                checkStill("$theme ignored enhanced contrast") { enhanced = true; motion = true }
            }
        }
    }

    @Test fun continuousClocksFollowElapsedFramesButHarborTicksOnTenths() {
        var active by mutableStateOf(false)
        var motion by mutableStateOf(true)
        val clocks = mutableMapOf<World, FloatState?>()
        compose.setContent {
            CompositionLocalProvider(LocalPaperMotionEnabled provides motion) {
                for (world in World.entries) {
                    val phase = rememberOpeningPhase(world, active)
                    SideEffect { clocks[world] = phase }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { active = true }
        fun sample(ms: Long): Map<World, Float> {
            compose.mainClock.advanceTimeBy(ms)
            return compose.runOnIdle { clocks.mapValues { it.value!!.floatValue } }
        }
        // Drain repeatOnLifecycle's Main dispatch, then measure between delivered frames.
        sample(256)
        val first = sample(160)
        val next = sample(16)
        val later = sample(400)
        for (world in World.entries) {
            val period = if (world == World.Orbit) 360_000L else 12_000L
            val interval = (next.getValue(world) - first.getValue(world)) * period
            val total = (later.getValue(world) - next.getValue(world)) * period
            if (world == World.Port) {
                assertTrue("Unexpected pixel step: $interval", interval < .01f || kotlin.math.abs(100f - interval) < .01f)
                assertEquals(400f, total, .01f)
            } else {
                assertEquals("$world $first -> $next", 16f, interval, .01f)
                assertEquals(world.name, 400f, total, .01f)
            }
        }
        compose.runOnUiThread { motion = false }
        compose.mainClock.advanceTimeBy(64)
        assertTrue(clocks.values.all { it == null })
        compose.mainClock.autoAdvance = true
    }

    @Test @Config(qualifiers = "w320dp-h720dp-mdpi")
    fun narrowHighContrastOpenings() = render("narrow", enhanced = true)

    @Test fun settingsPickerKeepsExistingKeysAndCanReturnToDefault() {
        var style by mutableStateOf(ThemeStyle.DEFAULT)
        compose.setContent {
            CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(style)) {
                MogeTheme(Appearance.PAPER) {
                    SettingsSection("外观") { ThemeStylePicker(style) { style = it } }
                }
            }
        }
        val options = listOf("苔庭" to "plain-paper", "星轨" to "frame", "像素港" to "keyin",
            "构成" to "vermilion", "潮汐" to "indigo", "默认" to "default")
        for ((title, key) in options) {
            compose.onNodeWithTag("theme-style-dropdown").performClick()
            compose.onNodeWithText(title).performScrollTo().assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(key, style.preference) }
        }
    }

    private fun render(viewport: String, reading: Boolean = false, enhanced: Boolean = false) {
        var style by mutableStateOf(ThemeStyle.DEFAULT)
        var appearance by mutableStateOf(Appearance.PAPER)
        var mode by mutableStateOf(ConversationMode.SOLVE)
        var page by mutableStateOf("start")
        val contrast = if (enhanced) ThemeContrast.ENHANCED else ThemeContrast.SYSTEM
        val question = "设抛物线 y = x²，直线 y = x + 2，求两条曲线的交点。"
        val titles = listOf("抛物线与直线的交点", "海边的夏天", "月相为什么会变化？", "数列求和", "光的折射")
        val entries = titles.mapIndexed { index, title ->
            HistoryEntry(ConversationEntity(id = "$index", title = title, createdAt = Instant.parse("2026-12-08T02:24:00Z"),
                conversationMode = if (index == 1) "CHAT" else "SOLVE"), "", questionPreview = if (index == 0) question else title)
        }
        compose.setContent {
            root = LocalView.current
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalThemePreferences provides ThemePreferences(style, contrast),
                LocalDensity provides if (enhanced) Density(density.density, 2f) else density,
            ) {
                MogeTheme(appearance) {
                    CompositionLocalProvider(LocalPaperMotionEnabled provides false) {
                        PaperNavigationLayers {
                            if (page == "history") {
                                HistoryContent(HistoryUiState(entries = entries, loading = false, autoCleanupEnabled = false),
                                    {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
                            } else {
                                val existing = page == "reading" || page == "draft"
                                val state = if (!existing) SolveUiState(conversationMode = mode) else SolveUiState(
                                    conversationId = "1", items = listOf(
                                        SolveItem.Question("q", question, emptyList(), "", true),
                                        if (page == "draft") SolveItem.Answer("a", AnswerState.STREAMING, "",
                                            reasoning = "先把直线方程代入，再展开括号、合并同类项。接下来检查两个根是否都满足原方程。".repeat(2),
                                            modelLabel = "Moge", durationMs = 4200L)
                                        else SolveItem.Answer("a", AnswerState.COMPLETED, "联立两个方程，消去 y，得：\n\n因式分解，得 (x + 1)(x − 2) = 0。\n\n所以 x = −1 或 x = 2，分别代入直线方程即可得到两个交点的坐标。",
                                            finalAnswer = "A (−1, 1)，B (2, 4)")
                                    ))
                                ConversationScaffold(if (existing) titles[0] else "", if (existing) ({}) else null,
                                    newConversationMode = mode.takeUnless { existing }, onSelectMode = { mode = it },
                                    opening = { WorldOpening(mode) }, actions = { ConversationActions(existing, {}, {}, {}) },
                                    footer = {
                                        if (enhanced) Spacer(Modifier.height(28.dp).testTag("notice"))
                                        FollowUpBar(state, {}, {}, {}, {}, {}, {}, {})
                                    }) { padding ->
                                    SolveList(state, {}, {}, { _, _ -> }, {}, {}, contentPadding = padding)
                                }
                            }
                        }
                    }
                }
            }
        }
        for (theme in ThemeStyle.entries.drop(1)) {
            for (day in listOf(Appearance.PAPER, Appearance.CHALK)) {
                compose.runOnIdle { style = theme; appearance = day; page = "start"; mode = ConversationMode.SOLVE }
                compose.onNodeWithTag("world-opening").assertIsDisplayed()
                val header = compose.onNodeWithTag("conversation-header").fetchSemanticsNode().boundsInRoot
                val composer = compose.onNodeWithTag("conversation-composer").fetchSemanticsNode().boundsInRoot
                val greeting = compose.onNodeWithTag("world-greeting").fetchSemanticsNode().boundsInRoot
                assertTrue(header.bottom < greeting.top && greeting.bottom < composer.top)
                if (enhanced) {
                    val notice = compose.onNodeWithTag("notice").fetchSemanticsNode().boundsInRoot
                    val input = compose.onNodeWithTag("composer-surface").fetchSemanticsNode().boundsInRoot
                    assertTrue(notice.bottom <= input.top)
                }
                val switch = compose.onNodeWithTag("conversation-mode-switch")
                switch.assertIsEnabled()
                compose.onNodeWithContentDescription("添加附件").assertIsDisplayed()
                    .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                capture("$viewport-$theme-$day")
                switch.performClick()
                compose.onNodeWithText("新对话").assertIsDisplayed()
                compose.onNodeWithText("今天聊", substring = true).assertIsDisplayed()
                if (reading) {
                    compose.runOnIdle { page = "draft" }
                    compose.onNodeWithTag("world-progress").assertIsDisplayed()
                    val pad = compose.onNodeWithTag("answer-scratch-pad").assertIsDisplayed()
                    val collapsed = pad.fetchSemanticsNode().boundsInRoot.height
                    pad.performClick()
                    assertTrue(pad.fetchSemanticsNode().boundsInRoot.height > collapsed)
                    capture("draft-$theme-$day")
                    pad.performClick()
                }
            }
            if (reading) {
                compose.runOnIdle { page = "history" }
                compose.onNodeWithTag("history-card-0").assertIsDisplayed()
                capture("history-$theme")
                compose.runOnIdle { page = "reading"; appearance = Appearance.PAPER }
                compose.onNodeWithTag("world-opening").assertDoesNotExist()
                compose.onNodeWithTag("answer-header").assertIsDisplayed()
                capture("reading-$theme")
            }
        }
        compose.runOnIdle { style = ThemeStyle.DEFAULT; page = "start" }
        compose.onNodeWithTag("world-opening").assertDoesNotExist()
        compose.onNodeWithText("今天聊点什么？").assertIsDisplayed()
    }

    private fun capture(name: String) = compose.runOnIdle {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        try {
            root.draw(Canvas(bitmap))
            val file = File("build/ui-preview/worlds/$name.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally { bitmap.recycle() }
    }
}

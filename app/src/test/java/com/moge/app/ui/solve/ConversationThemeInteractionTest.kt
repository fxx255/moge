package com.moge.app.ui.solve

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.junit4.createComposeRule
import com.moge.app.data.prefs.Appearance
import com.moge.app.data.prefs.ThemePreferences
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.domain.ConversationMode
import com.moge.app.ui.theme.LocalPaperMotionEnabled
import com.moge.app.ui.theme.LocalThemePreferences
import com.moge.app.ui.theme.MogeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w700dp-h400dp")
class ConversationThemeInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun customHeadersKeepModeAndAttachmentControlsInTheirSlots() {
        var style by mutableStateOf(ThemeStyle.DEFAULT)
        var mode by mutableStateOf(ConversationMode.SOLVE)
        val actions = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(style = style)) {
                MogeTheme(Appearance.PAPER) {
                    val state = SolveUiState(conversationMode = mode)
                    ConversationScaffold("", null, newConversationMode = mode, onSelectMode = { mode = it },
                        actions = { ConversationActions(false, {}, {}, {}) },
                        footer = {
                            FollowUpBar(state, {}, {}, {}, { actions.add("camera") }, { actions.add("photos") },
                                {}, {}, onPickDocument = { actions.add("file") })
                        },
                    ) { padding -> SolveList(state, {}, {}, { _, _ -> }, {}, {}, contentPadding = padding) }
                }
            }
        }

        fun geometry() = listOf("conversation-header", "conversation-mode-switch", "conversation-composer")
            .map { compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }

        val baseline = geometry()
        val names = listOf("拍照", "从相册选图", "上传文档")
        var menuBaseline: List<androidx.compose.ui.geometry.Rect>? = null
        for (theme in listOf(ThemeStyle.DEFAULT, ThemeStyle.VERMILION, ThemeStyle.INDIGO)) {
            compose.runOnIdle { style = theme }
            val (header, picker, composer) = geometry()
            assertEquals(baseline.first(), header)
            assertEquals(baseline.last(), composer)
            // The glass capsule and poster title have different widths but share the same anchor.
            assertEquals(baseline[1].left, picker.left, 1f)
            assertEquals(baseline[1].center.y, picker.center.y, 1f)
            assertTrue(picker.height >= baseline[1].height)
            assertTrue(picker.right <= compose.onNodeWithContentDescription("历史对话").fetchSemanticsNode().boundsInRoot.left)
            compose.onNodeWithTag("conversation-mode-switch").performClick()
            compose.onNodeWithText("新对话").assertIsDisplayed()
            compose.onNodeWithTag("conversation-mode-switch").performClick()
            compose.onNodeWithText("新题目").assertIsDisplayed()

            for (name in names) {
                compose.onNodeWithContentDescription("添加附件").performClick()
                val bounds = names.map {
                    compose.onNodeWithContentDescription(it).assertIsEnabled().fetchSemanticsNode().boundsInWindow
                }
                if (menuBaseline == null) menuBaseline = bounds
                assertEquals(menuBaseline, bounds)
                compose.onNodeWithContentDescription(name).performClick()
                compose.onNodeWithContentDescription(name).assertDoesNotExist()
            }
        }
        assertEquals(List(3) { listOf("camera", "photos", "file") }.flatten(), actions)
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun vermilionModeTitleAndIconTransitionTogetherWhileHeaderActionsStayPut() {
        var mode by mutableStateOf(ConversationMode.SOLVE)
        compose.setContent {
            CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(style = ThemeStyle.VERMILION)) {
                MogeTheme(Appearance.PAPER) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density, 2f),
                        LocalPaperMotionEnabled provides true,
                    ) {
                        ConversationScaffold("", null, actions = { ConversationActions(false, {}, {}, {}) },
                            footer = {}, newConversationMode = mode, onSelectMode = { mode = it }) {}
                    }
                }
            }
        }

        val title = compose.onNodeWithTag("conversation-mode-switch")
        val icons = compose.onAllNodesWithTag("conversation-mode-icon", useUnmergedTree = true)
        fun headerBounds() = listOf(
            title.fetchSemanticsNode().boundsInRoot,
            compose.onNodeWithTag("conversation-header").fetchSemanticsNode().boundsInRoot,
            compose.onNodeWithContentDescription("历史对话").fetchSemanticsNode().boundsInRoot,
            compose.onNodeWithContentDescription("设置").fetchSemanticsNode().boundsInRoot,
        )
        val before = headerBounds()
        icons.assertCountEquals(1)
        compose.mainClock.autoAdvance = false
        try {
            title.performClick()
            compose.mainClock.advanceTimeBy(64)
            icons.assertCountEquals(2)
            compose.onNodeWithText("新题目", useUnmergedTree = true).assertExists()
            compose.onNodeWithText("新对话", useUnmergedTree = true).assertExists()
            assertEquals(before, headerBounds())

            title.performClick()
            compose.mainClock.advanceTimeBy(400)
            icons.assertCountEquals(1)
            compose.onNodeWithText("新题目").assertIsDisplayed()
            compose.onNodeWithText("新对话").assertDoesNotExist()
            assertEquals(before, headerBounds())
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun recordingThemeTitlesFitAtDoubleFontScale() {
        var style by mutableStateOf(ThemeStyle.VERMILION)
        var mode by mutableStateOf(ConversationMode.SOLVE)
        compose.setContent {
            CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(style = style)) {
                MogeTheme(Appearance.PAPER) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                        val state = SolveUiState(conversationMode = mode)
                        ConversationScaffold("", null, newConversationMode = mode, onSelectMode = { mode = it },
                            actions = { ConversationActions(false, {}, {}, {}) },
                            footer = { FollowUpBar(state, {}, {}, {}, {}, {}, {}, {}) },
                        ) { padding -> SolveList(state, {}, {}, { _, _ -> }, {}, {}, contentPadding = padding) }
                    }
                }
            }
        }

        for (theme in listOf(ThemeStyle.VERMILION, ThemeStyle.INDIGO)) {
            compose.runOnIdle { style = theme }
            for (title in listOf("新题目", "新对话")) {
                val layouts = mutableListOf<TextLayoutResult>()
                val text = compose.onNodeWithText(title, useUnmergedTree = true).assertIsDisplayed()
                text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                val visibleWidth = text.fetchSemanticsNode().boundsInRoot.width
                val inkWidth = layout.getLineRight(0) - layout.getLineLeft(0)
                assertFalse("$theme $title lost text", layout.didOverflowHeight || layout.isLineEllipsized(0))
                assertTrue("$theme $title ink $inkWidth exceeds viewport $visibleWidth",
                    inkWidth <= visibleWidth + 1f)
                compose.onNodeWithContentDescription("添加附件").assertIsDisplayed().assertIsEnabled()
                compose.onNodeWithTag("conversation-mode-switch").performClick()
            }
        }
    }
}

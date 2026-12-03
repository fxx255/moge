package com.moge.app.ui.solve

import android.graphics.Bitmap
import android.text.Spanned
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moge.app.data.prefs.Appearance
import com.moge.app.data.prefs.ThemePreferences
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.data.prefs.UserSettings
import com.moge.app.ui.markdown.BaselineLatexSpan
import com.moge.app.ui.settings.DisplaySettingsSection
import com.moge.app.ui.settings.ModelChoice
import com.moge.app.ui.settings.ModelProfileDropdown
import com.moge.app.ui.theme.LocalThemePreferences
import com.moge.app.ui.theme.MogeTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DisplayScaleDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun answerMarginsKeepNewThemesSymmetricAndReflowNativeContent() {
        var style by mutableStateOf(ThemeStyle.DEFAULT)
        var size by mutableIntStateOf(17)
        var state by mutableStateOf(AnswerState.COMPLETED)
        val answer = "先计算加权平均值。\n\n" + """
            ${'$'}${'$'}
            \begin{aligned}
            c(x)\bmod g(x)&=c_6(x^2+1)+c_5(x^2+x+1)\\
            &+c_4(x^2+x)+1\\
            &=(c_6+c_5+c_4)x^2+(c_5+c_4)x+(c_6+c_5+1).
            \end{aligned}
            ${'$'}${'$'}

            | A | B | C | D | E | F |
            |---|---|---|---|---|---|
            | 内容一 | 内容二 | 内容三 | 内容四 | 内容五 | 最后一列 |
        """.trimIndent()
        compose.setContent {
            CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(style = style)) {
                MogeTheme(Appearance.PAPER, bodyTextSizeSp = size) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("answer-width-shell")) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                            AnswerSheet(SolveItem.Answer("width", state, answer), {}, {}, true, { _, _ -> })
                        }
                    }
                }
            }
        }
        val shell = compose.onNodeWithTag("answer-width-shell")
        val header = compose.onNodeWithTag("answer-header")
        val table = compose.onNodeWithTag("markdown-table")
        val density = compose.activity.resources.displayMetrics.density
        for (theme in listOf(ThemeStyle.DEFAULT, ThemeStyle.PLAIN_PAPER, ThemeStyle.FRAME, ThemeStyle.DEFAULT)) {
            val start = if (theme == ThemeStyle.DEFAULT) 40f else 12f
            val end = if (theme == ThemeStyle.DEFAULT) 16f else 12f
            for (textSize in listOf(17, 32)) {
                compose.runOnIdle { style = theme; size = textSize }
                val layoutWidth = shell.fetchSemanticsNode().size.width - (start + end) * density
                val inset = header.getUnclippedBoundsInRoot().left - shell.getUnclippedBoundsInRoot().left
                assertEquals("$theme leading inset", start, inset.value, 1f)
                assertEquals("$theme table width", layoutWidth, table.fetchSemanticsNode().size.width.toFloat(), 2f)
                compose.runOnIdle {
                    val view = native(compose.activity.window.decorView).first { it.text.startsWith("先计算加权平均值") }
                    assertEquals("$theme answer width", layoutWidth, view.width.toFloat(), 2f)
                    val text = view.text as Spanned
                    val spans = text.getSpans(0, text.length, BaselineLatexSpan::class.java)
                    assertTrue("$theme formula rendered at ${textSize}sp", spans.isNotEmpty())
                    assertTrue(spans.all { it.drawable.bounds.width() <= view.width - view.totalPaddingLeft - view.totalPaddingRight })
                }
            }
        }
        compose.runOnIdle { style = ThemeStyle.FRAME; state = AnswerState.STREAMING }
        val streaming = header.getUnclippedBoundsInRoot().left
        compose.runOnIdle { state = AnswerState.COMPLETED }
        assertEquals(streaming, header.getUnclippedBoundsInRoot().left)
        assertEquals(12f, (header.getUnclippedBoundsInRoot().left - shell.getUnclippedBoundsInRoot().left).value, 1f)

        val scroll = compose.onNodeWithTag("markdown-table-scroll").performScrollTo()
        val lastCell = compose.onNodeWithTag("markdown-table-cell-0-5")
        val beforeSlide = lastCell.getUnclippedBoundsInRoot().left
        scroll.performTouchInput { swipeLeft() }
        assertTrue(lastCell.getUnclippedBoundsInRoot().left < beforeSlide)
    }

    @Test fun modelDropdownOptionsFollowInterfaceScale() {
        val scale = mutableIntStateOf(100)
        var selected by mutableStateOf("a")
        compose.setContent {
            MogeTheme(Appearance.PAPER, uiScalePercent = scale.intValue) {
                Column {
                    ModelProfileDropdown("照片识题", listOf(ModelChoice("a", "模型 A", ""), ModelChoice("b", "模型 B", "")),
                        selected, "", true, "scaled-model-selector", { selected = it ?: "a" })
                }
            }
        }
        val field = compose.onNodeWithTag("scaled-model-selector")
        val option = compose.onNodeWithTag("scaled-model-selector-option-b")
        val optionText = compose.onNodeWithText("模型 B", useUnmergedTree = true)
        field.performClick()
        val normalHeight = option.fetchSemanticsNode().size.height
        val normalTextHeight = optionText.fetchSemanticsNode().size.height
        compose.onNodeWithTag("scaled-model-selector-option-a").performClick()
        compose.runOnIdle { scale.intValue = 150 }
        field.performClick()
        option.performScrollTo().assertIsDisplayed()
        assertEquals(normalHeight * 1.5f, option.fetchSemanticsNode().size.height.toFloat(), 1f)
        assertEquals(normalTextHeight * 1.5f, optionText.fetchSemanticsNode().size.height.toFloat(), 2f)
        option.performClick()
        compose.runOnIdle { assertEquals("b", selected) }
    }

    @Test fun displayControlsResizeTextAndInterfaceWithReadableMathInBothThemes() {
        var prefs by mutableStateOf(UserSettings())
        val formula = """\begin{aligned}
            c(x)\bmod g(x)&=c_6(x^2+1)+c_5(x^2+x+1)\\
            &+c_4(x^2+x)+1\\
            &=(c_6+c_5+c_4)x^2\\
            &+(c_5+c_4)x+(c_6+c_5+1).
            \end{aligned}""".trimIndent()
        compose.setContent {
            MogeTheme(prefs.appearance, bodyTextSizeSp = prefs.bodyTextSizeSp, uiScalePercent = prefs.uiScalePercent) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                        .verticalScroll(rememberScrollState()).padding(12.dp)) {
                        DisplaySettingsSection(prefs, { prefs = prefs.copy(bodyTextSizeSp = it) },
                            { prefs = prefs.copy(uiScalePercent = it) })
                        Box(Modifier.size(48.dp).testTag("size-probe"))
                        AnswerSheet(SolveItem.Answer("size", AnswerState.COMPLETED,
                            "将它们代入 \$\$c(x)=c_6x^6+c_5x^5+c_4x^4+1\$\$，可得：\n\n$$\n$formula\n$$",
                            regenerateRequestId = "r"), {}, {}, true, { _, _ -> })
                    }
                }
            }
        }
        fun choose(tag: String, label: String) {
            compose.onNodeWithTag(tag).performScrollTo().performClick()
            compose.onNode(hasText(label) and hasAnyAncestor(isPopup())).performScrollTo().performClick()
            compose.onNode(isPopup()).assertDoesNotExist()
        }
        // Measure layout size even when the settings dropdown leaves the probe below the scroll viewport.
        fun probe() = compose.onNodeWithTag("size-probe").fetchSemanticsNode().size.width.toFloat()
        fun answerView() = native(compose.activity.window.decorView).first { it.text.startsWith("将它们代入") }
        val initialSize = probe()
        compose.waitForIdle()
        val initialText = answerView().textSize
        for (appearance in listOf(Appearance.PAPER, Appearance.CHALK)) {
            compose.runOnIdle { prefs = prefs.copy(appearance = appearance) }
            for (percent in listOf(150, 75, 100)) {
                choose("interface-scale-selector", "$percent%")
                choose("body-text-size-selector", "24")
                assertEquals(initialSize * percent / 100f, probe(), 1f)
                compose.waitForIdle()
                compose.runOnIdle {
                    val view = answerView()
                    assertEquals(initialText * percent / 100f * 24f / 17f, view.textSize, 1f)
                    val text = view.text as Spanned
                    val spans = text.getSpans(0, text.length, BaselineLatexSpan::class.java)
                    assertTrue("Formula spans must survive size changes", spans.isNotEmpty())
                    spans.forEach { span ->
                        assertTrue("Formula must fit inside its text view",
                            span.drawable.bounds.width() <= view.width - view.totalPaddingLeft - view.totalPaddingRight)
                        val line = view.layout.getLineForOffset(text.getSpanStart(span))
                        val top = view.totalPaddingTop + view.layout.getLineBaseline(line) - span.baselineOffset(view.paint)
                        assertTrue("Formula top must remain visible", top >= 0f)
                        assertTrue("Formula bottom must remain visible", top + span.drawable.bounds.height() <= view.height)
                    }
                    assertFalse("No source/error fallback", text.contains("[部分内容无法渲染"))
                    assertEquals(0, view.scrollY)
                }
                compose.onNodeWithContentDescription("分享对话图片").performScrollTo().assertIsDisplayed()
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                    try {
                        File(instrumentation.targetContext.getExternalFilesDir(null), "display-$appearance-$percent.png")
                            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    } finally { bitmap.recycle() }
                }
            }
        }
    }

    private fun native(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { native(view.getChildAt(it)) }
        else -> emptyList()
    }
}

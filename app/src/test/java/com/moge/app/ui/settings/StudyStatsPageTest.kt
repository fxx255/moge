package com.moge.app.ui.settings

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import com.moge.app.data.db.*
import com.moge.app.data.prefs.Appearance
import com.moge.app.data.prefs.ThemeContrast
import com.moge.app.data.prefs.ThemePreferences
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.ui.theme.LocalPaperMotionEnabled
import com.moge.app.ui.theme.LocalThemePreferences
import com.moge.app.ui.theme.MogeTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudyStatsPageTest {
    @get:Rule val compose = createComposeRule()
    private val empty = StudyStats(0, 0, 0, 0, emptyList(), emptyList())
    private val sample = StudyStats(24, 9, 4, 6, listOf(
        StudyCategory("math", "高等数学", 15),
        StudyCategory("signals", "信号与系统", 10),
        StudyCategory("english", "英语", 5),
        StudyCategory(null, null, 3),
    ), listOf(
        ModelStudyStats("示例模型 A", UsageCount(32, false), UsageCount(41654, false),
            UsageCount(21356, false), 5234.0, 126.7),
        ModelStudyStats("示例模型 B", UsageCount(2, true), UsageCount(null, true),
            UsageCount(816, true), null, null),
    ))

    @Test fun switchingPeriodsAndRestoringAnEmptyWindowNeverShowsStaleTotals() {
        var state by mutableStateOf(StudyStatsState(StudyPeriod.WEEK, empty))
        var retries = 0
        compose.setContent {
            MogeTheme {
                CompositionLocalProvider(LocalPaperMotionEnabled provides false) {
                    StudyStatsPage(state, {}, { state = StudyStatsState(it, sample) }, { retries++ })
                }
            }
        }
        compose.onNodeWithText("这段时间还没有学习记录").assertIsDisplayed()
        compose.onNodeWithText("近 30 天").performClick().assertIsSelected()
        compose.onNodeWithText("高等数学").assertIsDisplayed()
        compose.onNodeWithText("全部").performClick().assertIsSelected()
        compose.runOnIdle { state = StudyStatsState(StudyPeriod.ALL) }
        compose.onNodeWithText("高等数学").assertDoesNotExist()
        compose.onNodeWithText("正在统计…").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(failed = true) }
        compose.onNodeWithText("重新加载").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun enhancedContrastUsesTextInsteadOfAnIndeterminateSpinner() {
        compose.setContent {
            CompositionLocalProvider(LocalThemePreferences provides ThemePreferences(contrast = ThemeContrast.ENHANCED)) {
                MogeTheme {
                    CompositionLocalProvider(LocalPaperMotionEnabled provides true) {
                        StudyStatsPage(StudyStatsState(StudyPeriod.MONTH), {}, {}, {})
                    }
                }
            }
        }
        compose.onNodeWithText("正在统计…").assertIsDisplayed()
    }

    @Test fun readableAcrossThemesAndLargeFontWithIncompleteUsage() {
        var style by mutableStateOf(ThemeStyle.DEFAULT)
        var large by mutableStateOf(false)
        lateinit var root: View
        compose.setContent {
            root = LocalView.current
            val pref = if (large) ThemePreferences(style, contrast = ThemeContrast.ENHANCED) else ThemePreferences(style)
            CompositionLocalProvider(LocalThemePreferences provides pref) {
                MogeTheme(if (style == ThemeStyle.FRAME || large) Appearance.CHALK else Appearance.PAPER) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides if (large) Density(density.density, 1.8f) else density) {
                        StudyStatsPage(StudyStatsState(StudyPeriod.WEEK, sample), {}, {}, {})
                    }
                }
            }
        }
        for (theme in listOf(ThemeStyle.DEFAULT, ThemeStyle.PLAIN_PAPER, ThemeStyle.FRAME, ThemeStyle.INDIGO)) {
            compose.runOnIdle { style = theme }
            compose.onNodeWithText("连续活跃天数").assertIsDisplayed()
            compose.onNodeWithText("未分类").assertIsDisplayed()
            compose.runOnIdle {
                val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                try {
                    root.draw(Canvas(image))
                    val file = File("build/ui-preview/study/$theme.png")
                    file.parentFile?.mkdirs()
                    file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                } finally { image.recycle() }
            }
        }
        compose.runOnIdle { large = true }
        compose.onNodeWithTag("study-stats").performScrollToNode(hasText("≥2 次调用"))
        compose.onNodeWithText("≥2 次调用").assertIsDisplayed()
        compose.onNodeWithTag("study-stats").performScrollToIndex(5)
        compose.onNodeWithText("≥816").assertIsDisplayed()
        compose.onNodeWithText("≥ 表示", substring = true).assertIsDisplayed()
    }
}

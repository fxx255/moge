package com.moge.app.ui.solve

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.createGraph
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moge.app.ui.LocalPaperSwipeNavigation
import com.moge.app.ui.PaperNavHost
import com.moge.app.ui.PaperSwipeDestination
import com.moge.app.ui.PaperSwipeNavigation
import com.moge.app.ui.PaperSwipeTarget
import com.moge.app.ui.components.LocalPaperPageMotion
import com.moge.app.ui.components.PageSwipeSurface
import com.moge.app.ui.components.excludePageSwipe
import com.moge.app.ui.theme.LocalPaperMotionEnabled
import com.moge.app.ui.theme.MogeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageSwipeHandoffDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private lateinit var swipe: PaperSwipeNavigation
    private val commits = mutableListOf<String>()
    private var taps = 0

    @Test fun aSecondSwipeCanReverseOrContinueBeforeTheFirstLands() {
        setContent()
        firstSwipe()
        touch { drag(-1); up() }
        settleAt("a", "b", "a")

        firstSwipe()
        touch { drag(1); up() }
        settleAt("c", "b", "a", "b", "c")
    }

    @Test fun aHeldFollowUpDrawsFromTheHandoffPositionAndKeepsItsCommitDistance() {
        setContent()
        firstSwipe()
        touch { drag(1) }
        compose.mainClock.advanceTimeBy(850)
        compose.runOnIdle {
            assertEquals(listOf("b"), commits)
            val handoff = checkNotNull(swipe.session)
            assertEquals("c", handoff.target.destination.route)
            assertEquals(0f, handoff.progress, .001f)
        }
        touch { moveBy(Offset(width * .08f, 0f), delayMillis = 80); up() }
        settleAt("c", "b", "c")
    }

    @Test fun tapsExcludedTouchesAndCancelledDragsDoNotNavigateDuringSettle() {
        setContent()
        firstSwipe()
        touch { down(center); up() }
        touch { drag(1, verticalFraction = .04f); up() }
        touch { drag(1); cancel() }
        settleAt("b", "b")
        compose.runOnIdle { assertEquals(0, taps) }
    }

    @Test fun aLateTouchOnTheShieldUsesTheAlreadySettledPage() {
        setContent()
        firstSwipe()
        settleAt("b", "b")
        val point = compose.onRoot().fetchSemanticsNode().boundsInRoot.center
        compose.runOnIdle {
            assertNull(swipe.session)
            assertNull(swipe.finishing)
            assertEquals("b", swipe.followUpSource(point)?.destination?.route)
        }
    }

    @Test fun swipesStillWorkWithMotionDisabled() {
        setContent(motion = false)
        touch { drag(1); up() }
        compose.mainClock.advanceTimeBy(80)
        touch { drag(-1); up() }
        settleAt("a", "b", "a")
    }

    private fun setContent(motion: Boolean = true) {
        compose.setContent {
            MogeTheme {
                CompositionLocalProvider(LocalPaperMotionEnabled provides motion) {
                    nav = rememberNavController()
                    val routes = remember { listOf("a", "b", "c") }
                    val graph = remember(nav) {
                        nav.createGraph(startDestination = routes.first()) { routes.forEach { composable(it) {} } }
                    }
                    PaperNavHost(nav, graph, null) { entry ->
                        swipe = checkNotNull(LocalPaperSwipeNavigation.current)
                        val index = routes.indexOf(entry.destination.route)
                        val left = routes.getOrNull(index - 1)
                        val right = routes.getOrNull(index + 1)
                        PaperSwipeDestination(entry, target = { direction ->
                            (if (direction < 0) left else right)?.let { route ->
                                PaperSwipeTarget(route, nav.previousBackStackEntry?.takeIf {
                                    it.destination.route == route
                                }) { commits += route }
                            }
                        }) {
                            PageSwipeSurface(onLeft = left?.let { { nav.navigate(it) } },
                                onRight = right?.let { { nav.navigate(it) } }) {
                                Box(Modifier.fillMaxSize().then(LocalPaperPageMotion.current.readingModifier)) {
                                    Box(Modifier.fillMaxWidth().height(72.dp).excludePageSwipe())
                                    Button(onClick = { taps++ }, modifier = Modifier.align(Alignment.Center)) {
                                        Text("Open")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun firstSwipe() {
        touch { drag(1); up() }
        compose.mainClock.advanceTimeBy(80)
        compose.runOnIdle { assertTrue(swipe.session?.settling == true) }
    }

    private fun settleAt(route: String, vararg committedRoutes: String) {
        compose.mainClock.advanceTimeBy(1200)
        compose.runOnIdle {
            assertEquals(route, nav.currentDestination?.route)
            assertEquals(committedRoutes.toList(), commits)
        }
    }

    private fun touch(block: TouchInjectionScope.() -> Unit) = compose.onRoot().performTouchInput(block)

    private fun TouchInjectionScope.drag(direction: Int, verticalFraction: Float = .55f) {
        down(Offset(width * if (direction > 0) .2f else .8f, height * verticalFraction))
        moveBy(Offset(width * .25f * direction, 0f), delayMillis = 60)
        moveBy(Offset(width * .25f * direction, 0f), delayMillis = 60)
        advanceEventTime(120)
    }
}

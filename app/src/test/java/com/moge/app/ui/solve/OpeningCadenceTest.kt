package com.moge.app.ui.solve

import android.app.Application
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.moge.app.ui.theme.LocalPaperMotionEnabled
import com.moge.app.ui.theme.World
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Inject frame timestamps into the actual opening effects. No host display or FPS assumptions. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class OpeningCadenceTest {
    // The composition only hosts clock effects, so it needs no layout nodes.
    private class NoNodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    @After fun resetDispatcher() = Dispatchers.resetMain()

    @Test fun sixtyHertz() = checkFrames(oneSecondAt(60))
    @Test fun ninetyHertz() = checkFrames(oneSecondAt(90))
    @Test fun oneHundredAndTwentyHertz() = checkFrames(oneSecondAt(120))
    @Test fun variableRefreshAndDroppedFrames() = checkFrames(listOf(
        8_333_333L, 25_000_000L, 36_111_111L, 44_444_445L, 128_000_000L,
        139_111_111L, 210_000_000L, 218_333_333L, 226_666_667L, 1_000_000_000L,
    ))

    private fun oneSecondAt(hz: Int) = (1..hz).map { it * 1_000_000_000L / hz }

    private fun checkFrames(timestamps: List<Long>) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val loop = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(NoNodes(), recomposer)
        val phases = mutableMapOf<World, FloatState>()

        fun frame(nanos: Long, elapsed: Long = nanos) {
            // delay() observes milliseconds, but VSync supplies a non-zero nanosecond epoch.
            advanceTimeBy(nanos / 1_000_000 - currentTime)
            runCurrent()
            clock.sendFrame(155_000_000_000L + nanos)
            runCurrent()
            for ((world, phase) in phases) {
                val periodMs = if (world == World.Orbit) 360_000f else 12_000f
                val expectedMs = if (world == World.Port) (elapsed / 100_000_000L) * 100f else elapsed / 1_000_000f
                assertEquals("$world at $nanos ns", expectedMs, phase.floatValue * periodMs, .005f)
            }
        }

        try {
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            composition.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalPaperMotionEnabled provides true) {
                    for (world in World.entries) {
                        val phase = requireNotNull(rememberOpeningPhase(world, active = true))
                        SideEffect { phases[world] = phase }
                    }
                }
            }
            runCurrent()
            assertEquals(World.entries.toSet(), phases.keys)
            frame(0)
            for (tick in timestamps) frame(tick)

            // Held pages neither catch up the six seconds spent in the background
            // nor reset their phase. Pixel Harbor waits for the next full 100 ms.
            owner.lifecycle.currentState = Lifecycle.State.STARTED
            runCurrent()
            frame(4_000_000_000L, elapsed = 1_000_000_000L)
            frame(7_000_000_000L, elapsed = 1_000_000_000L)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            runCurrent()
            frame(7_000_000_000L, elapsed = 1_000_000_000L)
            frame(7_008_333_333L, elapsed = 1_008_333_333L)
            frame(7_100_000_000L, elapsed = 1_100_000_000L)
        } finally {
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            composition.dispose()
            recomposer.cancel()
            loop.cancelAndJoin()
            runCurrent()
        }
    }
}

package com.moge.app.ui

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SwipeTransitionTest {
    @Test fun `system back reversing a previous swipe has no horizontal transition`() {
        val swipe = SwipeTransition("conversation-entry", "new-entry", 1)
        assertEquals(1, swipe.directionFor("conversation-entry", "new-entry"))
        assertEquals(0, swipe.directionFor("new-entry", "conversation-entry"))
        val historySwipe = SwipeTransition("new-entry", "history-entry", 1)
        assertEquals(0, historySwipe.directionFor("history-entry", "new-entry"))
    }
    @Test fun `swiping to a reused entry has the explicit gesture direction regardless of pop`() {
        val swipe = SwipeTransition("new-entry", "conversation-entry", -1)
        assertEquals(-1, swipe.directionFor("new-entry", "conversation-entry"))
    }
    @Test fun `matching routes with fresh entries cannot inherit an earlier transition`() {
        val swipe = SwipeTransition("solve-1", "solve-2", 1)
        assertEquals(0, swipe.directionFor("solve-3", "solve-2"))
        assertEquals(0, swipe.directionFor("solve-1", "solve-4"))
    }

    @Test fun `the spring hands off the page within one physical pixel`() {
        for (width in listOf(360f, 1080f, 1920f)) {
            for ((start, end) in listOf(0.37f to 1f, 0.85f to 1f, 0.28f to 0f, 0.15f to 0f)) {
                val gestureVelocity = if (end == 1f) 8f else -8f
                val animation = TargetBasedAnimation(
                    spring(dampingRatio = 1f, stiffness = SwipeSettleStiffness,
                        visibilityThreshold = pageSettleThreshold(width)),
                    Float.VectorConverter, start, end,
                    AnimationVector1D(pageSettleVelocity(start, end, gestureVelocity)),
                )
                for (millis in 0L..animation.durationNanos / 1_000_000L) {
                    val position = animation.getValueFromNanos(millis * 1_000_000L)
                    assertTrue("$start to $end overshot at $millis ms: $position", position in 0f..1f)
                }
                val beforeHandoff = animation.getValueFromNanos(animation.durationNanos - 1)
                assertTrue("Remaining distance before $width px page hands off", abs(beforeHandoff - end) * width <= 1f)
            }
        }
    }

    @Test fun `a slower release still uses the finger velocity`() {
        assertEquals(0.4f, pageSettleVelocity(0.6f, 1f, 0.4f), 0f)
        assertEquals(-0.4f, pageSettleVelocity(0.6f, 1f, -0.4f), 0f)
        assertEquals(-0.4f, pageSettleVelocity(0.6f, 0f, -0.4f), 0f)
    }
}

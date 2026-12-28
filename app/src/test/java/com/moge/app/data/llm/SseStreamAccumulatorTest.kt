package com.moge.app.data.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SseStreamAccumulatorTest {
    @Test fun onlyRecoveryContextIsTrimmedAndSilentCompletionDoesNotEcho() = runTest {
        val events = mutableListOf<StreamEvent>()
        val a = SseStreamAccumulator { events += it }
        val reasoning = "起".repeat(ModelClient.MAX_REASONING_CAPTURE_CHARS + 1)
        a.appendReasoning(reasoning)
        a.appendAnswer("first")
        a.appendReasoning("末", publish = false)
        a.appendAnswer(" second")
        assertEquals("first second", a.answer.toString())
        assertEquals(reasoning.drop(2) + "末", a.reasoning.toString())
        assertEquals(
            listOf(StreamEvent.ReasoningDelta(reasoning), StreamEvent.AnswerDelta("first"), StreamEvent.AnswerDelta(" second")),
            events,
        )
    }

    @Test fun cancellationFromTheCollectorIsNeverConvertedIntoAnInterruptedAnswer() = runTest {
        val stop = CancellationException("stop")
        val a = SseStreamAccumulator { throw stop }
        assertSame(stop, runCatching { a.appendAnswer("中断前的正文") }.exceptionOrNull())
    }
}

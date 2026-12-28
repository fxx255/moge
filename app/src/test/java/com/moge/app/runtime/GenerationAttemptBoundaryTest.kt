package com.moge.app.runtime

import com.moge.app.data.db.RequestRepository
import com.moge.app.data.llm.MonotonicClock
import com.moge.app.runtime.GenerationManager.ActiveState
import com.moge.app.runtime.GenerationManager.GenerationRequest
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationAttemptBoundaryTest {
    private val request = GenerationRequest(
        conversationId = "c", userMessageId = "u", answerMessageId = "a", attemptId = "first",
        userText = "question", history = emptyList(), imageBase64s = emptyList(),
        webSearchEnabled = false, forceWebSearch = false, modelKey = "model", protocol = "chat",
    )

    @Test fun callbacksFromAnOldAttemptOrAnotherRequestCannotOverwriteTheCurrentOwner() = runTest {
        val owner = ActiveState(requestId = "r", attemptId = "new", partialText = "current")
        val active = MutableStateFlow(owner)
        val events = MutableSharedFlow<GenerationManager.GenerationEvent>()
        val old = GenerationStatusProjection(active, events, "r", request)
        old.started()
        old.running()
        old.reasoning("stale reasoning")
        old.answer("late delta", "stale answer")
        old.opening("old opening")
        old.reset("", "")
        old.completed("old reply")
        active.updateForAttempt("other", "new") { ActiveState() }
        assertEquals(owner, active.value)
        active.updateForAttempt("r", "new") { it.copy(partialText = "updated") }
        assertEquals("updated", active.value.partialText)
    }

    @Test fun firstConclusionBypassesThrottleAndInterruptionKeepsTheLatestPartialText() = runTest {
        val repo = mockk<RequestRepository>(relaxed = true)
        var ms = 5_000L
        val bridge = GenerationPersistenceBridge(repo, MonotonicClock { ms * 1_000_000 }, "r", request, "unrelated")
        assertEquals("", bridge.finalAnswer)
        bridge.partial = "a"
        bridge.checkpoint(openingChanged = false, textChanged = true)
        ms += 1
        bridge.finalAnswer = "42"
        bridge.checkpoint(openingChanged = true, textChanged = false)
        ms += GenerationManager.PARTIAL_FLUSH_INTERVAL_MS - 1
        bridge.partial = "ab"
        bridge.checkpoint(openingChanged = false, textChanged = true)
        coVerify(exactly = 2) { repo.savePartial(any(), any(), any(), any(), any()) }
        assertEquals("ab", bridge.partial)
        ms += 1
        bridge.checkpoint(openingChanged = false, textChanged = true)
        coVerifyOrder {
            repo.savePartial("r", "first", "a", partialAnswer = "")
            repo.savePartial("r", "first", "a", partialAnswer = "42")
            repo.savePartial("r", "first", "ab", partialAnswer = "42")
        }
    }

    @Test fun onlyContinuationRestoresSavedConclusionAndExpiredAttemptCannotStartStreaming() = runTest {
        val repo = mockk<RequestRepository>(relaxed = true)
        val resumed = request.copy(continuationText = "prefix")
        val bridge = GenerationPersistenceBridge(repo, MonotonicClock { 0L }, "r", resumed, "42")
        assertEquals("42", bridge.finalAnswer)
        assertEquals("prefix", bridge.partial)
        assertTrue(runCatching { bridge.markRunning() }.exceptionOrNull() is CancellationException)
    }
}

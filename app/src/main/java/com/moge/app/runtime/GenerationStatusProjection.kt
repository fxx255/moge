package com.moge.app.runtime

import com.moge.app.data.llm.GenerationTimer
import com.moge.app.data.parse.LiveFigureDraft
import com.moge.app.data.parse.ParsedReply
import com.moge.app.domain.RequestStatus
import com.moge.app.runtime.GenerationManager.ActiveState
import com.moge.app.runtime.GenerationManager.GenerationEvent
import com.moge.app.runtime.GenerationManager.GenerationRequest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Late network callbacks must not mutate the state of a newer attempt of the same request. */
internal fun MutableStateFlow<ActiveState>.updateForAttempt(
    requestId: String,
    attemptId: String,
    transform: (ActiveState) -> ActiveState,
) {
    update { if (it.requestId == requestId && it.attemptId == attemptId) transform(it) else it }
}

/** Publish replayable state first, then the matching transient UI event. */
internal class GenerationStatusProjection(
    private val active: MutableStateFlow<ActiveState>,
    private val events: MutableSharedFlow<GenerationEvent>,
    private val requestId: String,
    private val request: GenerationRequest,
) {
    private fun change(transform: (ActiveState) -> ActiveState) =
        active.updateForAttempt(requestId, request.attemptId, transform)

    suspend fun started() {
        if (request.continuationText.isNotEmpty()) change { it.copy(partialText = request.continuationText) }
        events.emit(
            GenerationEvent.Started(
                requestId = requestId,
                attemptId = request.attemptId,
                conversationId = request.conversationId,
                answerMessageId = request.answerMessageId,
            ),
        )
    }

    fun running() = change { it.copy(phase = RequestStatus.RUNNING) }

    suspend fun reasoning(text: String) {
        change { it.copy(reasoning = it.reasoning + text) }
        events.emit(
            GenerationEvent.Reasoning(
                requestId = requestId,
                attemptId = request.attemptId,
                conversationId = request.conversationId,
                text = text,
            ),
        )
    }

    fun figures(offset: Int, drafts: Map<Int, LiveFigureDraft>) = change { state ->
        val previous = state.liveFigures.filterKeys { it <= offset }
        val current = drafts.values.associate { draft ->
            val id = draft.figureId + offset
            id to draft.copy(figureId = id)
        }
        state.copy(liveFigures = previous + current)
    }

    fun opening(text: String) = change { it.copy(finalAnswer = text) }

    suspend fun answer(delta: String, partial: String) {
        change { it.copy(partialText = partial, answerStarted = true) }
        events.emit(
            GenerationEvent.AnswerDelta(
                requestId = requestId,
                attemptId = request.attemptId,
                conversationId = request.conversationId,
                text = delta,
                accumulated = partial,
            ),
        )
    }

    fun reset(partial: String, finalAnswer: String) =
        change { it.copy(partialText = partial, answerStarted = false, finalAnswer = finalAnswer) }

    fun completed(text: String) = change { it.copy(partialText = text, phase = RequestStatus.COMPLETED, liveFigures = emptyMap()) }

    suspend fun notifyCompleted(result: ParsedReply, timer: GenerationTimer, imagePaths: List<String>, finalText: String) {
        events.emit(
            GenerationEvent.Completed(
                requestId = requestId,
                attemptId = request.attemptId,
                conversationId = request.conversationId,
                answerMessageId = request.answerMessageId,
                result = result,
                timings = timer.snapshot(),
                answerImagePaths = imagePaths,
                mergedText = finalText,
            ),
        )
    }
}

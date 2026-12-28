package com.moge.app.data.llm

import com.moge.app.data.llm.ModelClient.Companion.MAX_REASONING_CAPTURE_CHARS

/** One accumulator per HTTP response. Publish full deltas, keeping only the
 * bounded reasoning tail needed for recovery. Protocols own terminal signals. */
internal class SseStreamAccumulator(private val emit: suspend (StreamEvent) -> Unit) {
    private val content = StringBuilder()
    private val reasoningTail = StringBuilder()
    val answer: CharSequence get() = content
    val reasoning: CharSequence get() = reasoningTail

    suspend fun appendAnswer(delta: String) {
        content.append(delta)
        emit(StreamEvent.AnswerDelta(delta))
    }

    suspend fun appendReasoning(delta: String, publish: Boolean = true) {
        reasoningTail.append(delta)
        val excess = reasoningTail.length - MAX_REASONING_CAPTURE_CHARS
        if (excess > 0) reasoningTail.delete(0, excess)
        if (publish) emit(StreamEvent.ReasoningDelta(delta))
    }
}

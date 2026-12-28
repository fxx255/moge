package com.moge.app.runtime

import android.util.Log
import com.moge.app.data.db.RequestRepository
import com.moge.app.data.llm.GenerationTimer
import com.moge.app.data.llm.MonotonicClock
import com.moge.app.runtime.GenerationManager.GenerationRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Per-attempt interruption snapshot. Updating the snapshot does not imply a DB write:
 * on interruption the owner always settles the latest values, even within the throttle window. */
internal class GenerationPersistenceBridge(
    private val repository: RequestRepository,
    private val clock: MonotonicClock,
    private val requestId: String,
    request: GenerationRequest,
    savedAnswer: String?,
    private val answerMessageId: String = request.answerMessageId,
) {
    private val attemptId = request.attemptId
    var partial = request.continuationText
    val retainedAnswer = savedAnswer?.takeIf { partial.isNotBlank() }.orEmpty()
    var finalAnswer = retainedAnswer
    private var lastFlushAt = 0L

    suspend fun markRunning() {
        if (!repository.markRunning(requestId, attemptId)) {
            throw CancellationException("这一轮已不是活动请求（attempt 过期或已终态）")
        }
    }

    suspend fun checkpoint(openingChanged: Boolean, textChanged: Boolean) {
        val now = clock.nanoTime() / 1_000_000
        if (openingChanged || (textChanged && now - lastFlushAt >= GenerationManager.PARTIAL_FLUSH_INTERVAL_MS)) {
            lastFlushAt = now
            flush()
        }
    }

    suspend fun flush() {
        repository.savePartial(requestId, attemptId, partial, partialAnswer = finalAnswer)
    }

    suspend fun completeDuration(timer: GenerationTimer) {
        withContext(NonCancellable) {
            try {
                repository.saveCompletedDuration(requestId, attemptId, answerMessageId, timer.snapshot().completedMs ?: 0L)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("MogeGen", "完成用时补写失败", error)
            }
        }
    }
}

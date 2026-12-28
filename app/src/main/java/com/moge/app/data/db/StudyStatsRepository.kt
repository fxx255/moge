package com.moge.app.data.db

import androidx.room.withTransaction
import com.moge.app.core.IoDispatcher
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

internal class StudyStatsRepository @Inject constructor(
    private val db: MogeDatabase,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    // Partial answers are written to request, not message. Don't rescan history for
    // every streaming chunk. Final answer metadata is committed with the message.
    fun observeStudyStats(window: StudyWindow): Flow<StudyStats> = db.invalidationTracker
        .createFlow("conversation", "notebook_category", "message")
        .map {
            val dao = db.conversationDao()
            val (groups, times, usage) = db.withTransaction {
                Triple(
                    dao.studyGroups(window.startMs, window.endMs),
                    dao.studyTimes(window.startMs, window.endMs),
                    dao.studyUsage(window.startMs, window.endMs),
                )
            }
            // Parse usage outside the transaction; never block writers on JSON.
            aggregateStudyStats(window, groups, times, usage)
        }.distinctUntilChanged().flowOn(io)
}

package com.moge.app.data.db

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.moge.app.data.llm.AnswerUsage
import com.moge.app.data.llm.AnswerUsageCodec
import com.moge.app.data.llm.UsageSample
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StudyStatsRepositoryTest {
    private lateinit var db: MogeDatabase
    private lateinit var stats: StudyStatsRepository
    private val window = StudyWindow(StudyPeriod.WEEK, LocalDate.of(2025, 10, 20), ZoneId.of("Asia/Shanghai"))

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MogeDatabase::class.java)
            .allowMainThreadQueries().build()
        stats = StudyStatsRepository(db, Dispatchers.Unconfined)
    }

    @After fun close() = db.close()

    private suspend fun ask(id: String, conversation: String, time: Long) = db.requestDao().insertMessage(
        MessageEntity(id, conversation, "user", "question", createdAt = Instant.ofEpochMilli(time)),
    )

    @Test fun followsCategoryEditsAndOnlyCountsOneConversationAcrossBranches() = runBlocking {
        stats.observeStudyStats(window).test {
            assertTrue(awaitItem().empty)
            db.withTransaction {
                db.notebookDao().insertCategory(NotebookCategoryEntity("n", "电路"))
                db.conversationDao().insertConversation(ConversationEntity("old", "旧题", categoryId = "n"))
                db.conversationDao().insertConversation(ConversationEntity("chat", "会话", conversationMode = "CHAT"))
                db.conversationDao().insertConversation(ConversationEntity("draft", "空草稿"))
                db.conversationDao().insertConversation(ConversationEntity("past", "旧题"))
                db.conversationDao().insertConversation(ConversationEntity("future", "明天"))
                ask("q0", "past", window.startMs - 1)
                ask("q1", "old", window.startMs)
                ask("q2", "old", window.endMs - 1)
                ask("q3", "chat", window.endMs - 1)
                ask("q4", "future", window.endMs)
            }
            val result = awaitItem()
            assertEquals(1L, result.solved)
            assertEquals(1L, result.chats)
            assertEquals(2, result.activeDays)
            assertEquals(1, result.streakDays)
            assertEquals(setOf(null, "电路"), result.categories.map { it.name }.toSet())
            assertTrue(result.models.isEmpty())
            db.notebookDao().deleteCategory("n")
            assertEquals(listOf(StudyCategory(null, null, 2L)), awaitItem().categories)
            cancelAndIgnoreRemainingEvents()
        }
        val month = stats.observeStudyStats(window.copy(period = StudyPeriod.MONTH)).first()
        assertEquals(2L, month.solved)
        assertEquals(3, month.activeDays)
    }

    @Test fun modelsReadOnlyRecordedAnswerMetadataNotPlaceholdersOrDraftFragments() = runBlocking {
        db.conversationDao().insertConversation(ConversationEntity("a", "题"))
        ask("q", "a", window.startMs)
        val usage = AnswerUsageCodec.encode(AnswerUsage().plus(UsageSample(43, 20, 8)).plus(UsageSample(2, null, 7)))
        val legacy = MessageEntity("old", "a", "assistant", "old text", createdAt = Instant.ofEpochMilli(window.startMs))
        val completed = legacy.copy(id = "answer", content = "answer text", modelLabel = "A", durationMs = 750, usageJson = usage)
        val dao = db.requestDao()
        dao.insertMessage(completed)
        dao.insertMessage(legacy)
        dao.insertMessage(legacy.copy(id = "empty", content = "", modelLabel = "no call"))
        dao.insertMessage(legacy.copy(id = "pending", content = "draft", modelLabel = "interrupted"))
        dao.insertRequest(RequestEntity(conversationId = "a", userMessageId = "q", answerMessageId = "pending",
            attemptId = "first", status = "INTERRUPTED", partialText = "incomplete"))
        dao.insertMessage(completed.copy(id = "last week", createdAt = Instant.ofEpochMilli(window.startMs - 1)))
        dao.insertMessage(completed.copy(id = "tomorrow", createdAt = Instant.ofEpochMilli(window.endMs)))
        val rows = stats.observeStudyStats(window).first().models
        assertEquals(listOf("A", ""), rows.map { it.label })
        assertEquals(UsageCount(2, false), rows.first().calls)
        assertEquals(UsageCount(45, false), rows.first().input)
        assertEquals(20.0, rows.first().tokensPerSecond!!, 0.0)
        assertEquals(UsageCount(1, true), rows.last().calls)
        assertNull(rows.last().output.value)
    }
}

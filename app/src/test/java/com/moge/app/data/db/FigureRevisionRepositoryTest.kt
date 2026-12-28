package com.moge.app.data.db

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class FigureRevisionRepositoryTest {
    private lateinit var db: MogeDatabase
    private lateinit var repo: FigureRevisionRepository
    private val answer = FigureOwner.Answer("a")
    private val notebook = FigureOwner.Notebook("entry")
    private val pages = listOf("one", "one", "other")
    private val stored = listOf("", "one", "", "one", "other", "")
    private fun raw(paths: List<String>) = RequestRepository.encodePathList(paths)

    @Before fun start() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MogeDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = FigureRevisionRepository(db.conversationDao(), db.notebookDao(), Dispatchers.IO)
        db.conversationDao().insertConversation(ConversationEntity("c", "Topic"))
        db.requestDao().insertMessage(MessageEntity("q", "c", "user", "Q", imagePaths = raw(stored)))
        db.requestDao().insertMessage(MessageEntity("a", "c", "assistant", "A", imagePaths = raw(stored)))
        db.notebookDao().insertEntry(NotebookEntryEntity(id = "entry", sourceConversationId = "c",
            sourceQuestionId = "q", sourceAnswerId = "a", title = "Topic", questionText = "Q",
            answerText = "A", figurePaths = raw(stored)))
    }

    @After fun close() = db.close()

    @Test fun exactSlotOnlyAndFavoriteSnapshotAreIndependent() = runBlocking {
        assertTrue(repo.replace(answer, pages, 1, "revision"))
        assertEquals(raw(listOf("", "one", "", "revision", "other", "")),
            db.conversationDao().getMessage("a")!!.imagePaths)
        assertEquals(raw(stored), db.notebookDao().getEntry("entry")!!.figurePaths)
        assertTrue(repo.replace(notebook, pages, 0, "favorite"))
        assertEquals(raw(listOf("", "favorite", "", "one", "other", "")),
            db.notebookDao().getEntry("entry")!!.figurePaths)
        assertFalse(repo.replace(answer, pages, 0, "stale"))
        assertEquals("A", db.conversationDao().getMessage("a")!!.content)
    }

    @Test fun cannotOverwriteActiveAnswersPhotosOrDeletedEntries() = runBlocking {
        db.requestDao().insertRequest(RequestEntity(conversationId = "c", userMessageId = "q",
            answerMessageId = "a", attemptId = "attempt", status = "RUNNING"))
        assertFalse(repo.replace(answer, pages, 0, "overwrite"))
        assertFalse(repo.replace(FigureOwner.Answer("q"), pages, 0, "not-a-figure"))
        assertFalse(repo.replace(notebook, pages, 4, "no slot"))
        assertFalse(repo.replace(notebook, pages, 0, ""))
        db.notebookDao().deleteEntries(listOf("entry"))
        assertFalse(repo.replace(notebook, pages, 0, "resurrect"))
        assertEquals(raw(stored), db.conversationDao().getMessage("a")!!.imagePaths)
        assertEquals(raw(stored), db.conversationDao().getMessage("q")!!.imagePaths)
    }

    @Test fun concurrentEditorsCannotLoseAnotherRevision() = runBlocking {
        val winners = (1..4).map { async { repo.replace(answer, pages, 1, "new$it") } }.awaitAll()
        assertEquals(1, winners.count { it })
    }
}

package com.moge.app.ui.solve

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.moge.app.data.db.ConversationRepository
import com.moge.app.data.db.MogeDatabase
import com.moge.app.data.db.RequestEntity
import com.moge.app.data.db.RequestRepository
import com.moge.app.data.llm.ModelException
import com.moge.app.data.llm.RequestSnapshot
import com.moge.app.data.prefs.SettingsRepository
import com.moge.app.data.prefs.AppLanguage
import com.moge.app.data.prefs.UserSettings
import com.moge.app.domain.FailureKind
import com.moge.app.domain.ConversationMode
import com.moge.app.domain.RequestStatus
import com.moge.app.domain.SolveMode
import com.moge.app.runtime.DraftStore
import com.moge.app.runtime.GenerationManager
import com.moge.app.runtime.GenerationManager.ActiveState
import com.moge.app.runtime.PosixAtomicFileShadow
import com.moge.app.runtime.SubmissionProtection
import com.moge.app.ui.Routes
import com.moge.app.ui.relayCaptureResults
import com.moge.app.ui.relayNewConversationMode
import com.moge.app.ui.capture.CaptureBatch
import com.moge.app.ui.capture.CaptureStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/**
 * 解题页 VM：发送 / 新题建会话 / 草稿消费 / 停止 / 重发与回滚。
 *
 * 管理器用桩（生成本身由 GenerationManagerTest 等覆盖）；Room、草稿用真实实现，
 * 这样「列表来自 Room」「草稿真的落盘」才是被测的。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, shadows = [PosixAtomicFileShadow::class])
class SolveViewModelTest {

    @Test fun sharedImagesMergeIntoCurrentBranchWithoutSendingOrChangingModeAndRejectOverflow() = runBlocking {
        val id = conversations.createConversation("已有对话", SolveMode.DETAILED, ConversationMode.CHAT).id
        val originalPhoto = photo()
        drafts.persist(drafts.reserveSave(id, "原来的输入", listOf(originalPhoto), conversationMode = ConversationMode.CHAT))
        val page = vm(id)
        page.awaitState { it.input == "原来的输入" }
        val share = com.moge.app.runtime.SharedImages("share-1", listOf(photo(), photo()), "一起看一下")
        page.acceptSharedImages(share)
        page.awaitState { it.photos.size == 3 }
        assertEquals("原来的输入\n一起看一下", page.uiState.value.input)
        assertEquals(ConversationMode.CHAT, page.uiState.value.conversationMode)
        page.acceptSharedImages(share)
        assertEquals("原来的输入\n一起看一下", drafts.load(id)!!.text)
        assertEquals(listOf(originalPhoto) + share.photoPaths, drafts.load(id)!!.photoPaths)
        val overflow = com.moge.app.runtime.SharedImages("share-overflow", (1..9).map { photo() }, "不能部分添加")
        assertTrue(runCatching { page.acceptSharedImages(overflow) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(3, page.uiState.value.photos.size)
        assertEquals("原来的输入\n一起看一下", page.uiState.value.input)
        assertTrue(conversations.messages(id).isEmpty())
        coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }
    }

    @Test fun `draft recovery must finish before a new page can send`() = runBlocking {
        val recovered = CompletableDeferred<DraftStore.Draft?>()
        drafts = spyk(drafts)
        coEvery { drafts.load(null) } coAnswers { recovered.await() }
        val page = vm(awaitDraft = false)
        page.onInputChange("输入不能抢在模式恢复前发送")
        page.awaitState { it.input.isNotEmpty() }
        assertFalse(page.uiState.value.canSend)
        page.send()
        dispatcher.scheduler.runCurrent()
        coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }

        page.requestNewConversationMode(ConversationMode.SOLVE)
        recovered.complete(DraftStore.Draft("旧对话草稿", emptyList(), conversationMode = ConversationMode.CHAT))
        page.awaitState { it.canSend && it.modeSelectable }
        page.selectConversationMode(ConversationMode.CHAT)
        page.selectConversationMode(ConversationMode.SOLVE)
        page.send()
        val sent = page.awaitState { it.items.size == 2 && !it.submitting }
        assertEquals(ConversationMode.SOLVE, sent.conversationMode)
        assertEquals("SOLVE", conversations.getConversation(sent.conversationId!!)!!.conversationMode)
        coVerify { manager.submit(match { it.conversationMode == ConversationMode.SOLVE }, any(), any(), any(), any(), protection) }
    }

    @Test fun `new page mode overrides shared draft mode and reused page receives later navigation intent`() = runBlocking {
        for (target in ConversationMode.entries) {
            val other = if (target == ConversationMode.SOLVE) ConversationMode.CHAT else ConversationMode.SOLVE
            drafts.persist(drafts.reserveSave(null, "保留待发内容", emptyList(), conversationMode = other))
            val page = vm(newMode = target)
            assertEquals(target, page.uiState.value.conversationMode)
            assertEquals("保留待发内容", page.uiState.value.input)
            assertEquals(target, drafts.load(null)!!.conversationMode)

            val navigationHandle = SavedStateHandle()
            val relay = collectors.launch { relayNewConversationMode(navigationHandle, page::requestNewConversationMode) }
            navigationHandle[Routes.NEW_CONVERSATION_MODE_RESULT] = other.name
            page.awaitState { it.conversationMode == other }
            assertEquals("保留待发内容", page.uiState.value.input)
            assertNull(navigationHandle.get<String>(Routes.NEW_CONVERSATION_MODE_RESULT))
            relay.cancel()
            page.send()
            val sent = page.awaitState { it.items.size == 2 && !it.submitting }
            assertEquals(other.name, conversations.getConversation(sent.conversationId!!)!!.conversationMode)
            page.requestNewConversationMode(target)
            assertEquals(other, page.uiState.value.conversationMode)
        }
    }

    @Test fun `retained chat draft keeps its mode when its saved conversation has been deleted`() = runBlocking {
        val old = conversations.createConversation("已删除对话", SolveMode.DETAILED, ConversationMode.CHAT)
        drafts.save(old.id, "继续对话", emptyList())
        val page = vm(old.id)
        page.awaitState { it.input == "继续对话" && it.conversationMode == ConversationMode.CHAT }
        conversations.deleteIdle(setOf(old.id))
        page.send()
        val sent = page.awaitState { it.items.size == 2 && !it.submitting }
        assertTrue(sent.conversationId != old.id)
        assertEquals("CHAT", conversations.getConversation(sent.conversationId!!)!!.conversationMode)
        coVerify { manager.submit(match { it.conversationMode == ConversationMode.CHAT }, any(), any(), any(), any(), protection) }
    }

    @Test fun `returning to a deleted chat exposes a selectable new page and keeps its draft`() = runBlocking {
        val old = conversations.createConversation("旧对话", SolveMode.DETAILED, ConversationMode.CHAT)
        val page = vm(old.id)
        page.awaitState { it.title == "旧对话" }
        page.onInputChange("返回后仍要保留的内容")
        page.awaitState { it.input == "返回后仍要保留的内容" }
        conversations.deleteIdle(setOf(old.id))
        val returned = page.awaitState { it.title == ConversationRepository.PLACEHOLDER_TITLE }
        assertNull(returned.conversationId)
        assertTrue(returned.modeSelectable)
        assertEquals(ConversationMode.CHAT, returned.conversationMode)
        assertEquals("返回后仍要保留的内容", returned.input)
        page.selectConversationMode(ConversationMode.SOLVE)
        page.awaitState { it.conversationMode == ConversationMode.SOLVE }
        page.send()
        val sent = page.awaitState { it.items.size == 2 && !it.submitting }
        assertTrue(sent.conversationId != old.id)
        assertEquals("SOLVE", conversations.getConversation(sent.conversationId!!)!!.conversationMode)
    }

    @Test fun `restored route whose conversation is missing can switch modes without sending first`() = runBlocking<Unit> {
        drafts.save("missing-conversation", "保留失效页面的草稿", emptyList())
        val page = vm("missing-conversation")
        val restored = page.awaitState { it.draftLoaded && it.input == "保留失效页面的草稿" }
        assertNull(restored.conversationId)
        assertTrue(restored.modeSelectable)
        page.selectConversationMode(ConversationMode.CHAT)
        page.awaitState { it.conversationMode == ConversationMode.CHAT }
    }

    @Test fun `chat choice persists with draft and stays fixed when history is reopened`() = runBlocking {
        drafts.clear(null)
        val first = vm()
        first.awaitState { it.modeSelectable }
        first.selectConversationMode(com.moge.app.domain.ConversationMode.CHAT)
        first.onInputChange("周末有什么好玩的")
        first.awaitState { it.conversationMode == com.moge.app.domain.ConversationMode.CHAT }
        withTimeout(3_000) { while (drafts.load(null)?.text != "周末有什么好玩的") { dispatcher.scheduler.runCurrent(); delay(10) } }
        val restored = vm()
        restored.awaitState { it.input == "周末有什么好玩的" && it.conversationMode == com.moge.app.domain.ConversationMode.CHAT }
        restored.send()
        val sent = restored.awaitState { it.items.size == 2 && !it.submitting }
        assertEquals("CHAT", conversations.getConversation(sent.conversationId!!)!!.conversationMode)
        assertFalse(sent.modeSelectable)
        restored.selectConversationMode(com.moge.app.domain.ConversationMode.SOLVE)
        restored.awaitState { it.conversationMode == com.moge.app.domain.ConversationMode.CHAT }
        val reopened = vm(sent.conversationId)
        reopened.awaitState { it.items.size == 2 && it.conversationMode == com.moge.app.domain.ConversationMode.CHAT }
        assertFalse(reopened.uiState.value.modeSelectable)
        assertNull(drafts.load(null))
    }

    // Keep Main continuations serialized, as on a device; IO may only enqueue them.
    private val dispatcher = StandardTestDispatcher()
    private val models = ViewModelStore()
    private lateinit var db: MogeDatabase
    private lateinit var requests: RequestRepository
    private lateinit var conversations: ConversationRepository
    private lateinit var drafts: DraftStore
    private lateinit var manager: GenerationManager
    private val protection = mockk<SubmissionProtection>(relaxed = true)
    private val active = MutableStateFlow(ActiveState())
    private val settings = mockk<SettingsRepository> {
        coEvery { current() } returns UserSettings(defaultSolveMode = SolveMode.CHECK_WORK)
        every { this@mockk.settings } returns kotlinx.coroutines.flow.flowOf(UserSettings(defaultSolveMode = SolveMode.CHECK_WORK))
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MogeDatabase::class.java).allowMainThreadQueries().build()
        requests = RequestRepository(db.requestDao(), Dispatchers.Unconfined)
        conversations = ConversationRepository(db.conversationDao(), Dispatchers.Unconfined)
        drafts = DraftStore(context)
        captureStore = CaptureStore(context)
        manager = mockk(relaxed = true) {
            every { this@mockk.active } returns this@SolveViewModelTest.active
            every { protectSubmission(any()) } returns protection
            every { protectSubmission(null) } returns protection
            // 真实落盘：用户消息 + 回答占位 + 请求记录，Room 流随之推送。
            coEvery { submit(any(), any(), any(), any(), any(), protection) } coAnswers {
                val submission = firstArg<GenerationManager.Submission>()
                requests.createRequest(
                    conversationId = submission.conversationId,
                    userMessageId = UUID.randomUUID().toString(),
                    answerMessageId = UUID.randomUUID().toString(),
                    attemptId = "att-1",
                    userText = submission.userText,
                    attachmentPaths = submission.attachmentPaths,
                    snapshotJson = "",
                    documentPaths = submission.documentPaths,
                    parentMessageId = submission.parentMessageId,
                )
            }
            coEvery { captureRetrySnapshot(any(), any(), any(), any()) } returns RequestSnapshot(model = "m")
        }
    }

    @After
    fun tearDown() {
        collectors.cancel()
        models.clear()
        dispatcher.scheduler.runCurrent()
        db.close()
        Dispatchers.resetMain()
    }

    private lateinit var captureStore: CaptureStore
    private val preparation = mockk<com.moge.app.runtime.QuestionPhotoPreparation>(relaxed = true)

    private fun vm(conversationId: String? = null, capture: CaptureBatch? = null, awaitDraft: Boolean = true,
                   newMode: ConversationMode? = null): SolveViewModel {
        val args = buildMap<String, Any?> {
            if (conversationId != null) put(Routes.ARG_CONVERSATION_ID, conversationId)
            if (capture != null) put(Routes.ARG_CAPTURE, Routes.encodeCapture(capture))
            put(Routes.ARG_DRAFT_MODE, newMode?.name)
        }
        val handle = SavedStateHandle(args)
        lastHandle = handle
        return SolveViewModel(handle, manager, requests, conversations, drafts, settings, captureStore, mockk(relaxed = true), preparation, localizedText = com.moge.app.core.localizedTestText()).also { model ->
            models.put(UUID.randomUUID().toString(), model)
            // stateIn(WhileSubscribed) 需要订阅者才会合成状态：模拟页面一直在看。
            collectors.launch { model.uiState.collect { } }
            dispatcher.scheduler.runCurrent()
            // Normal interactions start once the page enables sending; recovery races opt out.
            if (awaitDraft) model.awaitState { it.draftLoaded }
        }
    }

    private val collectors = CoroutineScope(SupervisorJob() + dispatcher)

    private lateinit var lastHandle: SavedStateHandle

    @Test fun `inline title rename updates the observed conversation and rejects deleted records`() = runBlocking<Unit> {
        val created = conversations.createConversation("原主题", SolveMode.DETAILED)
        val model = vm(created.id)
        model.awaitState { it.title == "原主题" }
        assertTrue(model.renameTitle("手动整理的英语笔记"))
        model.awaitState { it.title == "手动整理的英语笔记" }
        assertEquals("手动整理的英语笔记", vm(created.id).awaitState { it.title == "手动整理的英语笔记" }.title)
        assertFalse(model.renameTitle("  "))
        assertEquals("手动整理的英语笔记", conversations.getConversation(created.id)!!.title)
        conversations.discardIfEmpty(created.id)
        assertFalse(model.renameTitle("不能恢复删除的对话"))
        model.awaitState { it.notice == "这个对话已被删除" }
    }

    /** 私有 photos 目录里的一张真实（非空）照片。 */
    private fun photo(name: String = "p"): String =
        captureStore.newCameraFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }.absolutePath

    /**
     * Room 的 Flow 在自己的查询线程上发射：轮询到条件成立（最多 5 秒），
     * 而不是假设写入后同一帧就能看到。
     */
    private fun SolveViewModel.awaitState(predicate: (SolveUiState) -> Boolean): SolveUiState = runBlocking {
        withTimeout(5_000) {
            do {
                dispatcher.scheduler.runCurrent()
                if (predicate(uiState.value)) break
                delay(10)
            } while (true)
        }
        uiState.value
    }

    /** 造一条已中断的请求（含消息），返回其记录。 */
    private suspend fun interruptedRequest(conversationId: String, partial: String = "半截"): RequestEntity {
        val record = requests.createRequest(conversationId, "u-$partial", "a-$partial", "att-old", "原题", emptyList(), "{}")
        requests.interrupt(record.requestId, "att-old", partial, FailureKind.NETWORK, "网络断了")
        return requests.get(record.requestId)!!
    }

    @Test
    fun `document capture keeps blank question and sends persistent attachment independently`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File(context.cacheDir, "document-source.txt").apply { writeText("文档内部文字不进入输入框") }
        val document = captureStore.importDocument(android.net.Uri.fromFile(source))
        source.delete()
        val vm = vm(capture = CaptureBatch(emptyList(), SolveMode.DETAILED, documentPaths = listOf(document)))
        vm.awaitState { it.documentPaths == listOf(document) && it.canSend }
        assertEquals("", vm.uiState.value.input)
        vm.send()
        val state = vm.awaitState { it.items.size == 2 && it.documentPaths.isEmpty() }
        val message = conversations.messages(state.conversationId!!).first { it.role == "user" }
        assertEquals("", message.content)
        assertEquals(listOf(document), RequestRepository.decodePathList(message.documentPaths))
        assertTrue(File(document).isFile)
        assertNull(drafts.load(state.conversationId))
    }

    @Test
    fun `photo only placeholder follows interface language without changing stored or edited titles`() = runBlocking {
        val preferences = MutableStateFlow(UserSettings(interfaceLanguage = AppLanguage.ENGLISH,
            answerLanguage = AppLanguage.JAPANESE))
        every { settings.settings } returns preferences
        coEvery { settings.current() } coAnswers { preferences.value }
        val page = vm(capture = CaptureBatch(listOf(photo()), SolveMode.DETAILED))
        page.awaitState { it.canSend }
        page.send()
        val sent = page.awaitState { it.items.size == 2 && !it.submitting }
        val id = sent.conversationId!!
        assertEquals("Photo question", sent.title)
        assertEquals("", conversations.messages(id).first { it.role == "user" }.content)

        for ((language, expected) in listOf(
            AppLanguage.SIMPLIFIED_CHINESE to "图片题目",
            AppLanguage.TRADITIONAL_CHINESE to "圖片題目",
            AppLanguage.JAPANESE to "写真の問題",
            AppLanguage.ENGLISH to "Photo question",
        )) {
            preferences.value = preferences.value.copy(interfaceLanguage = language)
            page.awaitState { it.title == expected }
            assertEquals(ConversationRepository.PHOTO_PLACEHOLDER_TITLE, conversations.getConversation(id)!!.title)
        }
        preferences.value = preferences.value.copy(answerLanguage = AppLanguage.TRADITIONAL_CHINESE)
        dispatcher.scheduler.runCurrent()
        assertEquals("Photo question", page.uiState.value.title)

        val answerId = sent.items.filterIsInstance<SolveItem.Answer>().single().id
        db.requestDao().nameConversationFromAnswer(id, answerId, "Matrix multiplication")
        page.awaitState { it.title == "Matrix multiplication" }
        preferences.value = preferences.value.copy(interfaceLanguage = AppLanguage.JAPANESE)
        dispatcher.scheduler.runCurrent()
        assertEquals("Matrix multiplication", page.uiState.value.title)

        assertTrue(page.renameTitle(ConversationRepository.PHOTO_PLACEHOLDER_TITLE))
        page.awaitState { it.title == "图片题目" }
        preferences.value = preferences.value.copy(interfaceLanguage = AppLanguage.ENGLISH)
        dispatcher.scheduler.runCurrent()
        assertEquals("图片题目", page.uiState.value.title)
    }

    @Test
    fun `new question creates conversation then submits and clears input`() {
        val vm = vm()
        vm.onInputChange("  求 x^2 的导数  ")
        vm.send()
        val state = vm.awaitState { it.items.size == 2 && !it.submitting }

        val id = state.conversationId!!
        val conversation = runBlocking { db.conversationDao().getConversation(id) }!!
        assertEquals("求 x^2 的导数", conversation.title)
        assertEquals(SolveMode.CHECK_WORK.name, conversation.solveMode)
        coVerify {
            manager.submit(match { it.conversationId == id && it.userText == "求 x^2 的导数" }, any(), any(), any(), any(), protection)
        }
        assertEquals("", state.input)
        assertNull("新题目槽的草稿必须被消费", runBlocking { drafts.load(null) })
        assertTrue(state.items[0] is SolveItem.Question && (state.items[0] as SolveItem.Question).isFirst)
    }

    @Test
    fun `rejected submit discards the empty conversation and keeps the input`() {
        coEvery { manager.submit(any(), any(), any(), any(), any(), protection) } throws GenerationManager.AlreadyRunningException()
        val vm = vm()
        vm.onInputChange("题目")
        vm.send()
        val state = vm.awaitState { it.notice != null }

        assertNull("提交被拒时不能留下空会话", state.conversationId)
        assertTrue(runBlocking { db.conversationDao().observeConversations().first() }.isEmpty())
        assertEquals("题目", state.input)
        assertEquals("题目", runBlocking { drafts.load(null) }?.text)
    }

    @Test
    fun `missing vision configuration keeps text and photo draft and removes the empty conversation`() = runBlocking {
        val message = "当前模型不支持图片，请配置识题模型后重新发送"
        coEvery { manager.submit(any(), any(), any(), any(), any(), protection) } throws
            ModelException(ModelException.Kind.CONFIG_INVALID, message)
        val path = photo()
        val vm = vm(capture = CaptureBatch(listOf(path), SolveMode.DETAILED, note = "只做第二问"))
        vm.awaitState { it.photos == listOf(path) && it.input == "只做第二问" }
        vm.send()
        val state = vm.awaitState { it.notice != null && !it.submitting }

        assertEquals(message, state.notice)
        assertNull(state.conversationId)
        assertTrue(db.conversationDao().observeConversations().first().isEmpty())
        assertEquals("只做第二问", state.input)
        assertEquals(listOf(path), state.photos)
        assertTrue(state.canSend)
        val draft = drafts.load(null)!!
        assertEquals("只做第二问", draft.text)
        assertEquals(listOf(path), draft.photoPaths)
        assertTrue(File(path).isFile)
    }

    @Test
    fun `photo only submission with missing vision configuration keeps its photo and send action`() = runBlocking {
        coEvery { manager.submit(any(), any(), any(), any(), any(), protection) } throws
            ModelException(ModelException.Kind.CONFIG_INVALID, "请配置识题模型")
        val path = photo()
        val vm = vm(capture = CaptureBatch(listOf(path), SolveMode.DETAILED))
        vm.awaitState { it.photos == listOf(path) && it.canSend }
        vm.send()
        val state = vm.awaitState { it.notice != null && !it.submitting }

        assertEquals("", state.input)
        assertEquals(listOf(path), state.photos)
        assertTrue(state.canSend)
        assertNull(state.conversationId)
        assertTrue(db.conversationDao().observeConversations().first().isEmpty())
        assertEquals(listOf(path), drafts.load(null)!!.photoPaths)
        assertTrue(File(path).isFile)
    }

    @Test
    fun `missing vision configuration on follow up preserves existing history and draft`() = runBlocking {
        val existing = conversations.createConversation("原题", SolveMode.DETAILED)
        val record = interruptedRequest(existing.id)
        val messagesBefore = conversations.messages(existing.id)
        coEvery { manager.submit(any(), any(), any(), any(), any(), protection) } throws
            ModelException(ModelException.Kind.CONFIG_INVALID, "请配置识题模型")
        val path = photo()
        val vm = vm(existing.id)
        vm.addPhotos(listOf(path))
        vm.onInputChange("补充这张图")
        vm.send()
        val state = vm.awaitState { it.notice != null && !it.submitting }

        assertEquals("请配置识题模型", state.notice)
        assertEquals(existing.id, state.conversationId)
        assertEquals(messagesBefore, conversations.messages(existing.id))
        assertEquals(listOf(record), requests.forConversation(existing.id))
        assertEquals("补充这张图", state.input)
        assertEquals(listOf(path), state.photos)
        assertTrue(state.canSend)
        val draft = drafts.load(existing.id)!!
        assertEquals("补充这张图", draft.text)
        assertEquals(listOf(path), draft.photoPaths)
        assertTrue(File(path).isFile)
    }

    @Test
    fun `send is refused while another conversation is generating`() {
        active.value = ActiveState(requestId = "r", attemptId = "a", conversationId = "other", phase = RequestStatus.RUNNING)
        val vm = vm()
        vm.onInputChange("题目")
        vm.send()
        val state = vm.awaitState { it.notice != null }

        assertTrue(state.busyElsewhere)
        assertFalse(state.canSend)
        coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }
    }

    @Test
    fun `follow up in existing conversation submits to it`() = runBlocking {
        val existing = conversations.createConversation("旧题", SolveMode.DETAILED)
        val vm = vm(existing.id)
        vm.onInputChange("为什么")
        vm.send()
        vm.awaitState { it.items.size == 2 && !it.submitting }
        coVerify { manager.submit(match { it.conversationId == existing.id }, any(), any(), any(), any(), protection) }
        assertNull(drafts.load(existing.id))
    }

    @Test
    fun `draft is restored for the conversation`() = runBlocking {
        val existing = conversations.createConversation("旧题", SolveMode.DETAILED)
        drafts.save(existing.id, "没写完的追问", emptyList())
        val vm = vm(existing.id)
        assertEquals("没写完的追问", vm.awaitState { it.input.isNotEmpty() }.input)
    }

    @Test
    fun `live answer text comes from active state of this conversation only`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        val record = requests.createRequest(existing.id, "u1", "a1", "att", "题", emptyList(), "")
        val vm = vm(existing.id)
        active.value = ActiveState(
            requestId = record.requestId, attemptId = "att", conversationId = existing.id,
            phase = RequestStatus.RUNNING, answerMessageId = "a1", partialText = "正在写", answerStarted = true,
        )
        val streaming = vm.awaitState { s -> (s.items.lastOrNull() as? SolveItem.Answer)?.text == "正在写" }
        assertTrue(streaming.generating)
        assertEquals(AnswerState.STREAMING, (streaming.items.last() as SolveItem.Answer).state)

        // 另一道题的活动状态绝不串进这一页。
        active.value = active.value.copy(conversationId = "other", answerMessageId = "a1")
        val fenced = vm.awaitState { !it.generating }
        assertTrue(fenced.busyElsewhere)
        assertEquals("", (fenced.items.last() as SolveItem.Answer).text)
    }

    @Test fun `releasing a stream before Room delivers completion never rewinds the answer`() = runBlocking {
        val id = conversations.createConversation("题", SolveMode.DETAILED).id
        val request = requests.createRequest(id, "user", "answer", "attempt", "题", emptyList(), "")
        assertTrue(requests.savePartial(request.requestId, "attempt", "第一段"))
        val page = vm(id)
        val body = "第一段\n\n正在阅读的第四十段"
        fun SolveUiState.answer() = items.lastOrNull() as? SolveItem.Answer
        active.value = ActiveState(requestId = request.requestId, attemptId = "attempt", conversationId = id,
            answerMessageId = "answer", phase = RequestStatus.RUNNING, partialText = body, reasoning = "草稿")
        page.awaitState { it.generating && it.answer()?.text == body }
        // The last observed transaction still contains the short checkpoint when the owner releases.
        active.value = ActiveState()
        val waiting = page.awaitState { !it.generating }
        assertEquals(body, waiting.answer()?.text)
        assertEquals("草稿", waiting.answer()?.reasoning)
        assertTrue(requests.complete(request.requestId, "attempt", "answer", "$body。", finalAnswer = "结论"))
        val done = page.awaitState { it.answer()?.state == AnswerState.COMPLETED }.answer()!!
        assertEquals("$body。", done.text)
        assertEquals("结论", done.finalAnswer)
    }

    @Test
    fun `stop cancels the active request of this conversation with its attempt`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        active.value = ActiveState(requestId = "r1", attemptId = "att-9", conversationId = existing.id, phase = RequestStatus.RUNNING)
        vm(existing.id).stop()
        dispatcher.scheduler.runCurrent()
        coVerify { manager.cancel("r1", "att-9") }
    }

    @Test
    fun `stop ignores generation of another conversation`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        active.value = ActiveState(requestId = "r1", attemptId = "att", conversationId = "other", phase = RequestStatus.RUNNING)
        vm(existing.id).stop()
        coVerify(exactly = 0) { manager.cancel(any(), any()) }
    }

    @Test
    fun `interrupted last answer offers retry and retry hands over a new attempt`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        val record = interruptedRequest(existing.id)
        val vm = vm(existing.id)
        val failed = vm.awaitState { s -> (s.items.lastOrNull() as? SolveItem.Answer)?.state == AnswerState.FAILED }
        val answer = failed.items.last() as SolveItem.Answer
        assertEquals("半截", answer.text)
        assertEquals("网络断了", answer.failureMessage)
        assertEquals(record.requestId, answer.retryRequestId)

        // 管理器把新 attempt 登记成活动状态 ⇒ 不应回滚。
        coEvery { manager.submitRetry(record.requestId, any(), protection) } coAnswers {
            active.value = ActiveState(requestId = record.requestId, attemptId = secondArg(), conversationId = existing.id, phase = RequestStatus.PREPARING)
        }
        vm.retry(record.requestId)
        vm.awaitState { !it.submitting }
        val after = requests.get(record.requestId)!!
        assertEquals(RequestStatus.PREPARING.name, after.status)
        coVerify { manager.submitRetry(record.requestId, after.attemptId, protection) }
        assertTrue(after.attemptId != "att-old")
    }

    @Test
    fun `retry rejected by manager is rolled back to a retryable interruption`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        val record = interruptedRequest(existing.id)
        coEvery { manager.submitRetry(any(), any(), protection) } throws GenerationManager.AlreadyRunningException()
        val vm = vm(existing.id)
        vm.retry(record.requestId)
        val state = vm.awaitState { it.notice != null && !it.submitting }

        val after = requests.get(record.requestId)!!
        assertEquals("不能卡在 PREPARING", RequestStatus.INTERRUPTED.name, after.status)
        assertEquals("半截", after.partialText)
        assertTrue(state.notice!!.contains("另一段对话"))
    }

    @Test
    fun `old interruption is history once a newer question exists`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        val old = interruptedRequest(existing.id, partial = "旧")
        requests.createRequest(existing.id, "u-new", "a-new", "att-n", "新追问", emptyList(), "")
        val vm = vm(existing.id)
        val state = vm.awaitState { it.items.size == 4 }
        val oldAnswer = state.items.filterIsInstance<SolveItem.Answer>().first { it.id == "a-旧" }
        assertNull("旧中断不给重发入口", oldAnswer.retryRequestId)

        vm.retry(old.requestId)
        vm.awaitState { it.notice != null }
        coVerify(exactly = 0) { manager.submitRetry(any(), any(), matchNullable { true }) }
    }

    @Test
    fun `cancelled answer shows stopped without retry`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        val record = requests.createRequest(existing.id, "u1", "a1", "att", "题", emptyList(), "")
        requests.cancel(record.requestId, "att", "写到一半")
        val answer = vm(existing.id)
            .awaitState { s -> (s.items.lastOrNull() as? SolveItem.Answer)?.state == AnswerState.STOPPED }
            .items.last() as SolveItem.Answer
        assertEquals("写到一半", answer.text)
        assertNull(answer.retryRequestId)
    }

    @Test
    fun `completed last answer regenerates in place with a new attempt`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        val record = requests.createRequest(existing.id, "u1", "a1", "att-old", "题", emptyList(), "")
        requests.complete(record.requestId, "att-old", "a1", "旧答案")
        val vm = vm(existing.id)
        val done = vm.awaitState { s -> (s.items.lastOrNull() as? SolveItem.Answer)?.regenerateRequestId != null }
        assertEquals(record.requestId, (done.items.last() as SolveItem.Answer).regenerateRequestId)

        coEvery { manager.submitRetry(record.requestId, any(), protection) } coAnswers {
            active.value = ActiveState(requestId = record.requestId, attemptId = secondArg(), conversationId = existing.id, phase = RequestStatus.PREPARING)
        }
        vm.regenerate(record.requestId)
        vm.awaitState { !it.submitting }
        val after = requests.get(record.requestId)!!
        assertEquals(RequestStatus.PREPARING.name, after.status)
        assertTrue(after.attemptId != "att-old")
        assertEquals("回答位置复用", "a1", after.answerMessageId)
        coVerify { manager.submitRetry(record.requestId, after.attemptId, protection) }
    }

    @Test
    fun `regenerate rejected by manager rolls back to retryable interruption`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        val record = requests.createRequest(existing.id, "u1", "a1", "att-old", "题", emptyList(), "")
        requests.cancel(record.requestId, "att-old", "停在这")
        coEvery { manager.submitRetry(any(), any(), protection) } throws GenerationManager.AlreadyRunningException()
        val vm = vm(existing.id)
        vm.regenerate(record.requestId)
        vm.awaitState { it.notice != null && !it.submitting }
        val after = requests.get(record.requestId)!!
        assertEquals(RequestStatus.INTERRUPTED.name, after.status)
        assertEquals("旧正文还在", "停在这", after.partialText)
    }

    @Test
    fun `regenerate refuses an older answer once a newer question exists`() = runBlocking {
        val existing = conversations.createConversation("题", SolveMode.DETAILED)
        val old = requests.createRequest(existing.id, "u1", "a1", "att-old", "题", emptyList(), "")
        requests.complete(old.requestId, "att-old", "a1", "旧答案")
        requests.createRequest(existing.id, "u2", "a2", "att-n", "新追问", emptyList(), "")
        val vm = vm(existing.id)
        vm.awaitState { it.items.size == 4 }
        vm.regenerate(old.requestId)
        vm.awaitState { it.notice != null }
        coVerify(exactly = 0) { manager.submitRetry(any(), any(), matchNullable { true }) }
        assertEquals(RequestStatus.COMPLETED.name, requests.get(old.requestId)!!.status)
    }

    @Test fun `resume persists the saved prefix and reuses the question and answer positions`() = runBlocking {
        val conversation = conversations.createConversation("题", SolveMode.DETAILED)
        val record = interruptedRequest(conversation.id, partial = "已经保存的推导")
        val vm = vm(conversation.id)
        vm.awaitState { it.items.size == 2 }
        coEvery { manager.submitRetry(record.requestId, any(), protection) } coAnswers {
            active.value = ActiveState(requestId = record.requestId, attemptId = secondArg(),
                conversationId = conversation.id, phase = RequestStatus.PREPARING)
        }
        vm.resume(record.requestId)
        vm.awaitState { !it.submitting }
        val after = requests.get(record.requestId)!!
        assertEquals("已经保存的推导", com.moge.app.data.llm.SnapshotCodec.decode(after.snapshotJson)!!.continuationText)
        assertEquals(record.answerMessageId, after.answerMessageId)
        assertEquals(record.userMessageId, after.userMessageId)
        assertEquals(2, conversations.messages(conversation.id).size)
        coVerify(exactly = 1) { manager.submitRetry(record.requestId, after.attemptId, protection) }
    }

    @Test fun `resume with no saved text offers resend without starting a new attempt`() = runBlocking {
        val conversation = conversations.createConversation("题", SolveMode.DETAILED)
        val record = interruptedRequest(conversation.id, partial = "")
        val vm = vm(conversation.id)
        val state = vm.awaitState { it.items.size == 2 }
        assertNull((state.items.last() as SolveItem.Answer).resumeRequestId)
        vm.resume(record.requestId)
        vm.awaitState { it.notice != null && !it.submitting }
        assertEquals(record.attemptId, requests.get(record.requestId)!!.attemptId)
        coVerify(exactly = 0) { manager.submitRetry(any(), any(), matchNullable { true }) }
    }

    @Test fun `resume rejected at handoff retains the prefix as a recoverable interruption`() = runBlocking {
        val conversation = conversations.createConversation("题", SolveMode.DETAILED)
        val record = interruptedRequest(conversation.id, partial = "保留推导")
        val vm = vm(conversation.id)
        vm.awaitState { it.items.size == 2 }
        coEvery { manager.submitRetry(any(), any(), protection) } throws GenerationManager.AlreadyRunningException()
        vm.resume(record.requestId)
        vm.awaitState { it.notice != null && !it.submitting }
        val after = requests.get(record.requestId)!!
        assertEquals(RequestStatus.INTERRUPTED.name, after.status)
        assertEquals("保留推导", after.partialText)
    }

    // ---------------- P6：拍题首问与追问配图 ----------------

    @Test fun `gallery uses fixed saved chat mode before handing image to crop screen`() = runBlocking {
        val existing = conversations.createConversation("图片对话", SolveMode.DETAILED,
            com.moge.app.domain.ConversationMode.CHAT)
        val model = vm(existing.id, awaitDraft = false)
        var captureMode: com.moge.app.domain.ConversationMode? = null
        model.resolveConversationMode { captureMode = it }
        model.awaitState { captureMode != null }
        assertEquals(com.moge.app.domain.ConversationMode.CHAT, captureMode)
        val image = ClipboardImageFixture(ApplicationProvider.getApplicationContext<Context>())
        var cropPaths: List<String>? = null
        model.importPicked(listOf(image.uri)) { cropPaths = it }
        model.awaitState { !it.importingPhotos && cropPaths != null }
        verify(exactly = 0) { preparation.enqueue(any(), any()) }
        model.onPhotoCropStarted(cropPaths!!.single())
        model.savePhotoCrop(cropPaths!!.single(), com.moge.app.data.image.PhotoCropEdit())
        verify { preparation.beginCrop(cropPaths!!.single(), com.moge.app.domain.ConversationMode.CHAT) }
        coVerify { preparation.saveCrop(cropPaths!!.single(), com.moge.app.domain.ConversationMode.CHAT, any()) }
        assertTrue(model.uiState.value.photos.isEmpty())
        val queuedMode = CompletableDeferred<com.moge.app.domain.ConversationMode>()
        every { preparation.enqueue(cropPaths!!, any()) } answers { queuedMode.complete(secondArg()) ; Unit }
        model.addPhotos(cropPaths!!)
        model.awaitState { it.photos == cropPaths && queuedMode.isCompleted }
        assertEquals(com.moge.app.domain.ConversationMode.CHAT, queuedMode.await())
    }

    @Test
    fun `captured photos send originals without waiting for background presentation files`() {
        val a = photo()
        val b = photo()
        val vm = vm(capture = CaptureBatch(listOf(a, b), SolveMode.DETAILED, note = "补充说明"))
        val pending = vm.awaitState { it.photos.size == 2 }
        assertNull(pending.conversationId)
        assertEquals("补充说明", pending.input)
        coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }
        assertNull(lastHandle.get<String>(Routes.ARG_CAPTURE))
        verify { preparation.enqueue(listOf(a, b), com.moge.app.domain.ConversationMode.SOLVE) }
        // A companion may finish before send. It must never become a model attachment.
        val companion = com.moge.app.data.image.QuestionPhotoFiles.output(a,
            com.moge.app.data.image.QuestionPhotoFiles.fingerprint(a)!!)
        companion.writeBytes(byteArrayOf(4, 5, 6))
        vm.send()
        val sent = vm.awaitState { it.items.size == 2 && !it.submitting }
        val conversation = runBlocking { db.conversationDao().getConversation(sent.conversationId!!) }!!
        assertEquals(SolveMode.CHECK_WORK.name, conversation.solveMode)
        assertEquals(File(a).canonicalPath, conversation.coverImage)
        coVerify(exactly = 1) { manager.submit(match {
            it.solveMode == SolveMode.CHECK_WORK && it.attachmentPaths == listOf(File(a).canonicalPath, File(b).canonicalPath)
        }, any(), any(), any(), any(), protection) }
        assertArrayEquals(byteArrayOf(1, 2, 3), File(a).readBytes())
    }

    @Test
    fun `return from camera appends photos without replacing conversation or existing draft`() = runBlocking {
        val existing = conversations.createConversation("已有对话", SolveMode.DETAILED)
        drafts.save(existing.id, "已有文字", emptyList())
        val vm = vm(existing.id)
        vm.awaitState { it.input == "已有文字" }
        val path = photo()
        val navigationHandle = SavedStateHandle()
        collectors.launch { relayCaptureResults(navigationHandle, vm::onCaptureResult) }
        navigationHandle[Routes.CAPTURE_RESULT] = Routes.encodeCapture(CaptureBatch(listOf(path), SolveMode.DETAILED, "拍照备注"))
        val state = vm.awaitState { it.photos == listOf(path) }
        assertEquals(existing.id, state.conversationId)
        assertEquals("已有文字\n拍照备注", state.input)
        assertTrue(state.items.isEmpty())
        assertNull(navigationHandle.get<String>(Routes.CAPTURE_RESULT))
        assertNull(lastHandle.get<String>(Routes.ARG_CAPTURE))
        val second = photo()
        navigationHandle[Routes.CAPTURE_RESULT] = Routes.encodeCapture(CaptureBatch(listOf(second), SolveMode.DETAILED, ""))
        assertEquals(existing.id, vm.awaitState { it.photos == listOf(path, second) }.conversationId)
        coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }
    }

    @Test
    fun `sending a retained draft after source history deletion creates a new conversation`() = runBlocking {
        val old = conversations.createConversation("已删除对话", SolveMode.DETAILED)
        drafts.save(old.id, "继续提问", emptyList())
        val vm = vm(old.id)
        vm.awaitState { it.input == "继续提问" }
        conversations.deleteIdle(setOf(old.id))
        vm.send()
        val state = vm.awaitState { it.items.size == 2 && !it.submitting }
        assertTrue(state.conversationId != old.id)
        assertEquals("继续提问", (state.items.first() as SolveItem.Question).text)
        assertNull(conversations.getConversation(old.id))
        assertEquals("", state.input)
    }

    @Test
    fun `rejected capture keeps photos and note in the input for a manual resend`() {
        coEvery { manager.submit(any(), any(), any(), any(), any(), protection) } throws GenerationManager.AlreadyRunningException()
        val a = photo()
        val vm = vm(capture = CaptureBatch(listOf(a), SolveMode.DETAILED, note = "只做第 2 问"))
        vm.awaitState { it.photos.isNotEmpty() }
        vm.send()
        val state = vm.awaitState { it.notice != null && !it.submitting }

        assertNull(state.conversationId)
        assertEquals(listOf(a), state.photos)
        assertEquals("只做第 2 问", state.input)
        assertTrue("照片在就能直接再点发送", state.canSend || state.busyElsewhere)
    }

    @Test
    fun `send protects synchronously and releases when attachment preparation is cancelled`() {
        val path = photo()
        val preparing = CompletableDeferred<Unit>()
        drafts = spyk(drafts)
        coEvery { drafts.persistAttachments(listOf(path)) } coAnswers {
            verify(exactly = 1) { manager.protectSubmission(null) }
            preparing.complete(Unit)
            awaitCancellation()
        }
        val page = vm(capture = CaptureBatch(listOf(path), SolveMode.DETAILED))
        page.awaitState { it.photos == listOf(path) && it.canSend }

        page.send()
        verify(exactly = 1) { manager.protectSubmission(null) }
        dispatcher.scheduler.runCurrent()
        assertTrue(preparing.isCompleted)

        models.clear()
        dispatcher.scheduler.runCurrent()
        verify(exactly = 1) { protection.close() }
        coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }
    }

    @Test
    fun `missing photo blocks the send before any conversation is created`() {
        // Use the capture handoff, which waits for draft restoration before adding photos.
        val vm = vm(capture = CaptureBatch(listOf("/data/nowhere/gone.jpg"), SolveMode.DETAILED))
        vm.awaitState { it.photos.isNotEmpty() }
        vm.send()
        val state = vm.awaitState { it.notice != null && !it.submitting }

        assertNull(state.conversationId)
        verify(exactly = 1) { protection.close() }
        assertTrue(runBlocking { db.conversationDao().observeConversations().first() }.isEmpty())
        coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }
        assertEquals("照片保留，让用户自己删", 1, state.photos.size)
    }

    @Test
    fun `follow up photos are sent with the text and saved in the draft meanwhile`() = runBlocking {
        val existing = conversations.createConversation("旧题", SolveMode.DETAILED)
        val vm = vm(existing.id)
        val p = photo()
        vm.addPhotos(listOf(p))
        vm.onInputChange("这张图第 3 步对吗")
        assertEquals("待发照片随草稿落盘", listOf(p), drafts.load(existing.id)?.photoPaths)

        vm.send()
        vm.awaitState { it.items.size == 2 && !it.submitting }
        coVerify {
            manager.submit(
                match { it.userText == "这张图第 3 步对吗" && it.attachmentPaths == listOf(File(p).canonicalPath) },
                any(), any(), any(), any(), protection,
            )
        }
        assertTrue(vm.uiState.value.photos.isEmpty())
        assertNull(drafts.load(existing.id))
    }

    @Test
    fun `photo count is capped at nine`() {
        val vm = vm()
        vm.addPhotos(List(CaptureStore.MAX_PHOTOS + 2) { "/p/$it.jpg" })
        val state = vm.awaitState { it.photos.isNotEmpty() }
        assertEquals(CaptureStore.MAX_PHOTOS, state.photos.size)
        assertFalse(state.canAddPhoto)
        assertTrue(state.notice!!.contains("最多"))
    }

    @Test fun `pasted image survives source removal draft restore and submission`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val existing = conversations.createConversation("图片追问", SolveMode.DETAILED)
        drafts.save(existing.id, "已有文字", emptyList())
        val image = ClipboardImageFixture(context, denyMetadata = true)
        val original = image.source.readBytes()
        val vm = vm(existing.id)
        vm.pasteImages(listOf(image.uri))
        val pending = vm.awaitState { it.photos.size == 1 && !it.importingPhotos }
        image.source.delete()
        assertEquals("已有文字", pending.input)
        val path = pending.photos.single()
        assertArrayEquals(original, File(path).readBytes())
        withTimeout(5_000) { while (drafts.load(existing.id)?.photoPaths != listOf(path)) delay(10) }
        val restored = vm(existing.id)
        assertEquals("已有文字", restored.awaitState { it.photos == listOf(path) }.input)
        restored.send()
        restored.awaitState { it.items.size == 2 && !it.submitting }
        coVerify { manager.submit(match {
            it.userText == "已有文字" && it.attachmentPaths == listOf(File(path).canonicalPath)
        }, any(), any(), any(), any(), protection) }
        assertTrue(restored.uiState.value.photos.isEmpty())
        assertTrue(File(path).exists())
    }

    @Test fun `consecutive pastes are serialized and excess images do not enter the draft`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = List(6) { ClipboardImageFixture(context) }
        val second = List(6) { ClipboardImageFixture(context) }
        val vm = vm()
        vm.pasteImages(first.map { it.uri })
        vm.pasteImages(second.map { it.uri })
        val state = vm.awaitState { it.photos.size == CaptureStore.MAX_PHOTOS && !it.importingPhotos }
        assertFalse(state.canAddPhoto)
        assertTrue(state.notice!!.contains("最多"))
        assertEquals(CaptureStore.MAX_PHOTOS, state.photos.distinct().size)
        assertTrue(state.photos.all { File(it).length() > 0 })
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(sdk = [33])
    fun `unreadable and corrupt pasted images do not discard valid images or text`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val valid = ClipboardImageFixture(context)
        val expired = ClipboardImageFixture(context, unreadable = true)
        val corrupt = ClipboardImageFixture(context, corrupt = true)
        val vm = vm()
        vm.onInputChange("保留问题")
        vm.pasteImages(listOf(expired.uri, valid.uri, corrupt.uri))
        val state = vm.awaitState { !it.importingPhotos && it.notice != null }
        assertEquals("Only the valid image is imported: ${state.notice}", 1, state.photos.size)
        assertEquals("保留问题", state.input)
        assertTrue(state.notice!!.contains("2 张图片"))
        assertArrayEquals(valid.source.readBytes(), File(state.photos.single()).readBytes())
        assertTrue(state.canSend)
    }

    @Test fun `sending waits for pasted image imports to finish`() = runBlocking {
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val image = ClipboardImageFixture(ApplicationProvider.getApplicationContext(), onOpen = {
            entered.countDown()
            check(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
        })
        val vm = vm()
        vm.onInputChange("问题")
        vm.pasteImages(listOf(image.uri))
        try {
            withTimeout(5_000) {
                while (entered.count != 0L) {
                    dispatcher.scheduler.runCurrent()
                    delay(10)
                }
            }
            val importing = vm.awaitState { it.importingPhotos }
            assertFalse(importing.canSend)
            assertFalse(importing.canAddPhoto)
            vm.send()
            coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }
        } finally { release.countDown() }
        val pending = vm.awaitState { it.photos.size == 1 && !it.importingPhotos }
        assertTrue(pending.canSend)
        vm.send()
        vm.awaitState { it.items.size == 2 && !it.submitting }
        coVerify(exactly = 1) { manager.submit(match { it.attachmentPaths.size == 1 }, any(), any(), any(), any(), protection) }
    }

    @Test
    fun `capture route arg round trips and rejects junk`() {
        val batch = CaptureBatch(listOf("/a.jpg", "/b c.jpg"), SolveMode.CHECK_WORK, "备注 & ?=")
        assertEquals(batch, Routes.decodeCapture(Routes.encodeCapture(batch)))
        assertNull(Routes.decodeCapture("not json"))
        assertNull("没有照片不算拍题", Routes.decodeCapture(Routes.encodeCapture(batch.copy(photoPaths = emptyList()))))
    }

    private suspend fun branchTurn(id: String, q: String, parent: String? = com.moge.app.data.db.ConversationBranches.AUTO_PARENT,
                                   pics: List<String> = emptyList()): RequestEntity {
        val record = requests.createRequest(id, q, "answer-$q", "attempt-$q", q, pics, "", parentMessageId = parent)
        assertTrue(requests.complete(record.requestId, record.attemptId, record.answerMessageId, "回答 $q"))
        return record
    }

    @Test fun quotingSurvivesDraftRestoreAndSendsFullLatexExactlyOnce() = runBlocking {
        val id = conversations.createConversation("引用", SolveMode.DETAILED).id
        branchTurn(id, "首问", null)
        val model = vm(id)
        model.awaitState { it.items.size == 2 }
        val excerpt = "条件".repeat(200) + "\n\n\$\$\\frac{x}{y}\$\$"
        assertTrue(model.quoteExcerpt(excerpt))
        model.awaitState { it.quotedExcerpt == excerpt }
        assertFalse(model.uiState.value.canSend)
        assertFalse(drafts.clearIfBaselineMatches(id, ""))
        assertTrue(drafts.referencedPhotoPaths().none { it.contains("条件") })
        model.onInputChange("为什么？")
        val restored = vm(id)
        restored.awaitState { it.quotedExcerpt == excerpt && it.input == "为什么？" }
        restored.send()
        val after = restored.awaitState { it.items.size == 4 && !it.submitting && it.quotedExcerpt == null }
        val question = after.items.filterIsInstance<SolveItem.Question>().last()
        val sent = QuotedQuestion("为什么？", excerpt)
        assertEquals(sent.message(), question.text)
        coVerify(exactly = 1) { manager.submit(match { it.userText == sent.message() }, any(), any(), any(), any(), protection) }
        assertNull(drafts.load(id))
        restored.editQuestion(question.id)
        val edit = restored.awaitState { it.editingQuestionId == question.id && it.input == "为什么？" && it.quotedExcerpt == excerpt && !it.switchingBranch }
        assertFalse(edit.canSend)
        restored.clearQuote()
        restored.awaitState { it.quotedExcerpt == null && it.input == "为什么？" && it.canSend }
        restored.cancelEditing()
        restored.awaitState { it.editingQuestionId == null && it.input.isEmpty() && it.quotedExcerpt == null }
        assertEquals(4, conversations.messages(id).size)
    }

    @Test fun typingDuringQuotedSubmitKeepsOnlyTheNextQuestion() = runBlocking {
        val id = conversations.createConversation("并发输入", SolveMode.DETAILED).id
        branchTurn(id, "首问", null)
        val model = vm(id)
        val sent = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        coEvery { manager.submit(any(), any(), any(), any(), any(), protection) } coAnswers {
            val submission = firstArg<GenerationManager.Submission>()
            sent.complete(Unit)
            resume.await()
            requests.createRequest(id, "u-new", "a-new", "att", submission.userText, emptyList(), "")
        }
        model.awaitState { it.items.size == 2 }
        model.onInputChange("为何如此")
        assertTrue(model.quoteExcerpt("条件"))
        model.send()
        model.awaitState { it.submitting && sent.isCompleted }
        model.onInputChange("下一个问题")
        assertFalse(model.quoteExcerpt("提交时的新引用"))
        resume.complete(Unit)
        val state = model.awaitState { !it.submitting && it.items.size == 4 && it.quotedExcerpt == null }
        assertEquals("下一个问题", state.input)
        assertEquals(DraftStore.Draft("下一个问题", emptyList()), drafts.load(id))
    }

    @Test fun quoteIsLocalToItsBranchAndRejectedSubmissionsRetainIt() = runBlocking {
        val id = conversations.createConversation("版本", SolveMode.DETAILED).id
        branchTurn(id, "原题", null)
        branchTurn(id, "左")
        branchTurn(id, "右", "answer-原题")
        val model = vm(id)
        model.awaitState { it.items.size == 4 }
        assertTrue(model.quoteExcerpt("右侧回答"))
        model.onInputChange("右侧草稿")
        model.switchVersion("左")
        model.awaitState { it.items.getOrNull(2)?.id == "左" && it.quotedExcerpt == null && !it.switchingBranch }
        assertTrue(model.quoteExcerpt("左侧回答"))
        model.switchVersion("右")
        model.awaitState { it.input == "右侧草稿" && it.quotedExcerpt == "右侧回答" && !it.switchingBranch }
        coEvery { manager.submit(any(), any(), any(), any(), any(), protection) } throws ModelException(ModelException.Kind.NOT_CONFIGURED, "未配置")
        model.send()
        val failed = model.awaitState { it.notice == "未配置" && !it.submitting }
        assertEquals("右侧草稿", failed.input)
        assertEquals("右侧回答", failed.quotedExcerpt)
        model.switchVersion("左")
        model.awaitState { it.quotedExcerpt == "左侧回答" && it.input.isEmpty() && !it.switchingBranch }
        Unit
    }

    @Test fun typingBeforeBranchDraftRecoveryFinishesPersistsToTheSelectedBranch() = runBlocking {
        val id = conversations.createConversation("提前输入", SolveMode.DETAILED).id
        branchTurn(id, "首问", null)
        branchTurn(id, "旧")
        branchTurn(id, "新", "answer-首问")
        val original = conversations
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        conversations = spyk(original)
        coEvery { conversations.messages(id) } coAnswers {
            entered.complete(Unit)
            release.await()
            original.messages(id)
        }
        val model = vm(id, awaitDraft = false)
        model.awaitState { entered.isCompleted }
        model.onInputChange("恢复之前输入的新草稿")
        release.complete(Unit)
        withTimeout(5_000) {
            do {
                dispatcher.scheduler.runCurrent()
                if (drafts.load(id + "__path__answer-新")?.text == "恢复之前输入的新草稿") break
                delay(10)
            } while (true)
        }
        model.awaitState { it.input == "恢复之前输入的新草稿" && it.editingQuestionId == null }
        assertEquals("恢复之前输入的新草稿", model.uiState.value.input)
        assertNull(model.uiState.value.editingQuestionId)
    }

    @Test fun editingMiddleQuestionPreservesOldDescendantsAndEachBranchDraft() = runBlocking {
        val id = conversations.createConversation("分支", SolveMode.DETAILED).id
        branchTurn(id, "最初问题", null)
        branchTurn(id, "旧追问")
        branchTurn(id, "旧后续")
        val before = conversations.messages(id)
        val model = vm(id)
        model.awaitState { it.items.size == 6 }
        model.onInputChange("旧分支待发草稿")
        model.editQuestion("旧追问")
        model.awaitState { it.editingQuestionId == "旧追问" && !it.switchingBranch }
        assertEquals("旧追问", model.uiState.value.input)
        assertFalse(model.uiState.value.canSend)
        model.onInputChange("修改后的追问")
        model.send()
        model.send()
        val state = model.awaitState { it.items.size == 4 && it.editingQuestionId == null && !it.submitting }
        assertEquals(listOf("最初问题", "修改后的追问"), state.items.filterIsInstance<SolveItem.Question>().map { it.text })
        val new = state.items.filterIsInstance<SolveItem.Question>().last()
        assertEquals(listOf("旧追问", new.id), new.versionIds)
        assertEquals(1, new.versionIndex)
        assertEquals(before, conversations.messages(id).filter { it.id in before.map { message -> message.id } })
        coVerify(exactly = 1) { manager.submit(match { it.userText == "修改后的追问" && it.parentMessageId == "answer-最初问题" }, any(), any(), any(), any(), protection) }
        model.onInputChange("新分支草稿")
        model.switchVersion("旧追问")
        model.awaitState { it.items.size == 6 && it.input == "旧分支待发草稿" && !it.switchingBranch }
        model.switchVersion(new.id)
        model.awaitState { it.items.size == 4 && it.input == "新分支草稿" && !it.switchingBranch }
        val restarted = vm(id)
        restarted.awaitState { it.items.size == 4 && it.input == "新分支草稿" }
        coVerify(exactly = 1) { manager.submit(any(), any(), any(), any(), any(), protection) }
    }

    @Test fun cancelAndRestartKeepEditDraftSeparateFromOrdinaryDraftAndSharedPhoto() = runBlocking {
        val id = conversations.createConversation("编辑", SolveMode.DETAILED).id
        branchTurn(id, "首问", null)
        val shared = photo()
        branchTurn(id, "追问", pics = listOf(shared))
        drafts.save(id, "普通草稿", emptyList())
        val model = vm(id)
        model.awaitState { it.input == "普通草稿" && it.items.size == 4 }
        model.editQuestion("追问")
        model.awaitState { it.photos == listOf(shared) && it.editingQuestionId != null && !it.switchingBranch }
        model.onInputChange("尚未发送的修改")
        model.removePhoto(shared)
        assertTrue(File(shared).isFile)
        val restarted = vm(id)
        restarted.awaitState { it.editingQuestionId == "追问" && it.input == "尚未发送的修改" && it.photos.isEmpty() }
        restarted.cancelEditing()
        restarted.awaitState { it.editingQuestionId == null && it.input == "普通草稿" && !it.switchingBranch }
        assertTrue(File(shared).isFile)
        assertEquals(4, conversations.messages(id).size)
    }

    @Test fun rejectedImageEditKeepsOriginalBranchAndEditedContent() = runBlocking {
        val id = conversations.createConversation("编辑失败", SolveMode.DETAILED).id
        branchTurn(id, "首问", null)
        branchTurn(id, "追问")
        val model = vm(id)
        model.awaitState { it.items.size == 4 }
        model.editQuestion("追问")
        model.awaitState { it.editingQuestionId != null && !it.switchingBranch }
        model.addPhotos(listOf(photo()))
        coEvery { manager.submit(any(), any(), any(), any(), any(), protection) } throws ModelException(ModelException.Kind.NOT_CONFIGURED, "没有识题模型")
        model.send()
        val state = model.awaitState { !it.submitting && it.notice == "没有识题模型" }
        assertEquals("追问", state.editingQuestionId)
        assertEquals("追问", state.input)
        assertEquals(1, state.photos.size)
        assertEquals(4, conversations.messages(id).size)
    }

    @Test fun hiddenBranchGenerationCanBeBrowsedWithoutStartingAnotherRequest() = runBlocking {
        val id = conversations.createConversation("后台分支", SolveMode.DETAILED).id
        branchTurn(id, "首问", null)
        branchTurn(id, "旧")
        val newer = branchTurn(id, "新", "answer-首问")
        val model = vm(id)
        model.awaitState { it.items.size == 4 && (it.items[2] as SolveItem.Question).id == "新" }
        active.value = ActiveState(requestId = newer.requestId, attemptId = newer.attemptId, conversationId = id,
            answerMessageId = newer.answerMessageId, phase = RequestStatus.RUNNING, partialText = "新分支正在生成")
        model.awaitState { it.generating }
        model.switchVersion("旧")
        model.awaitState { !it.generating && it.busyElsewhere && !it.switchingBranch && (it.items[2] as SolveItem.Question).id == "旧" }
        model.onInputChange("暂不能发")
        assertFalse(model.uiState.value.canSend)
        model.send()
        coVerify(exactly = 0) { manager.submit(any(), any(), any(), any(), any(), matchNullable { true }) }
        model.switchVersion("新")
        model.awaitState { it.generating && (it.items.last() as SolveItem.Answer).text == "新分支正在生成" }
        Unit
    }
}

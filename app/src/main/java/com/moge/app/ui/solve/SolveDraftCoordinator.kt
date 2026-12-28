package com.moge.app.ui.solve

import androidx.lifecycle.SavedStateHandle
import com.moge.app.R
import com.moge.app.core.LocalizedText
import com.moge.app.data.db.ConversationRepository
import com.moge.app.data.db.MessageEntity
import com.moge.app.data.db.RequestRepository
import com.moge.app.domain.ConversationMode
import com.moge.app.runtime.DraftStore
import com.moge.app.ui.Routes
import com.moge.app.ui.capture.CaptureStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A single editable draft, including its branch slot and monotonic edit revision.
 * All mutations happen on the ViewModel's main scope. Disk commits are revision-guarded. */
internal class SolveDraftCoordinator(
    private val scope: CoroutineScope,
    private val savedState: SavedStateHandle,
    private val conversationId: StateFlow<String?>,
    private val submitting: StateFlow<Boolean>,
    private val notice: MutableStateFlow<String?>,
    private val draftStore: DraftStore,
    private val conversationRepository: ConversationRepository,
    private val localizedText: LocalizedText,
) {
    val input = MutableStateFlow("")
    val quotedExcerpt = MutableStateFlow<String?>(null)
    val selectedMode = MutableStateFlow(ConversationMode.fromName(savedState.get<String>(Routes.ARG_DRAFT_MODE)))
    val photos = MutableStateFlow<List<String>>(emptyList())
    val importingPhotos = MutableStateFlow(false)
    val documents = MutableStateFlow<List<String>>(emptyList())
    /** 输入框（文字 + 待发照片）的编辑序号：每次改动 +1。发送成功后只有序号没变才清空输入与草稿。 */
    var editRevision = 0L
        private set

    /** 用户在草稿恢复完成前就开始打字：恢复结果不得覆盖新输入。 */
    private var draftRestored = false
    var draftSlot: String? = conversationId.value
        private set
    val editing = MutableStateFlow<MessageEntity?>(null)
    val switchingBranch = MutableStateFlow(false)
    val draftReady = CompletableDeferred<Unit>()
    val draftLoaded = MutableStateFlow(false)

    fun restoreDraft(preparePhotos: (List<String>) -> Unit) {
        val key = conversationId.value
        val initialSlot = draftSlot
        scope.launch {
            var normalSlot = initialSlot
            var restoredSlot = initialSlot
            var target: MessageEntity? = null
            val draft = try {
                if (key != null) {
                    // Resolve before enabling send, including pages whose Room flow is not active yet.
                    conversationRepository.getConversation(key)?.let {
                        selectedMode.value = ConversationMode.fromName(it.conversationMode)
                    }
                    normalSlot = normalDraftSlot(key)
                    restoredSlot = normalSlot
                    val targetId = draftStore.load(editMetaSlot(key))?.text
                    target = targetId?.let { id -> conversationRepository.messages(key).firstOrNull { it.id == id && it.role == "user" } }
                    target?.let { restoredSlot = editDraftSlot(key, it.id) }
                }
                draftStore.load(restoredSlot) ?: target?.let { originalDraft(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // 草稿读不出来不影响解题，空输入框即可
            }
            if (!draftRestored && conversationId.value == key) {
                draftSlot = restoredSlot
                editing.value = target
                input.value = draft?.text.orEmpty()
                quotedExcerpt.value = draft?.quotedExcerpt
                // 缺图引用照样恢复：发送时 persistAttachments 会明确报错，而不是悄悄丢图。
                photos.value = draft?.photoPaths.orEmpty().take(CaptureStore.MAX_PHOTOS)
                documents.value = draft?.documentPaths.orEmpty()
                if (key == null && savedState.get<String>(Routes.ARG_DRAFT_MODE) == null) {
                    selectedMode.value = draft?.conversationMode ?: ConversationMode.SOLVE
                }
            } else if (conversationId.value == key && draftSlot == initialSlot) {
                // Early typing belongs to the ordinary selected branch and supersedes recovery.
                draftSlot = normalSlot
                val reservation = reserveCurrent()
                val clearOld = if (initialSlot != normalSlot) draftStore.reserveSave(initialSlot, "", emptyList()) else null
                try {
                    draftStore.persist(reservation)
                    clearOld?.let { draftStore.persist(it) }
                    if (key != null && target != null) draftStore.clear(editMetaSlot(key))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    notice.value = localizedText.text(R.string.ui_could_not_save_draft_send_it_before_leaving_abaf0)
                }
            }
            draftRestored = true
            draftLoaded.value = true
            // A navigation mode takes precedence over the shared draft without discarding its contents.
            if (key == null && savedState.get<String>(Routes.ARG_DRAFT_MODE) != null) saveDraft()
            draftReady.complete(Unit)
            preparePhotos(photos.value)
        }
    }

    fun onInputChange(text: String) {
        if (switchingBranch.value) return
        input.value = text
        saveDraft()
    }
    fun quote(excerpt: String?): Boolean {
        if (!draftLoaded.value || switchingBranch.value || submitting.value) return false
        if (excerpt != null && (excerpt.isBlank() || conversationId.value == null)) return false
        quotedExcerpt.value = excerpt?.replace('\u0000', '\uFFFD')
        saveDraft()
        return true
    }

    private fun originalDraft(original: MessageEntity): DraftStore.Draft {
        val question = QuotedQuestion.fromMessage(original.content)
        return DraftStore.Draft(question.text, RequestRepository.decodePathList(original.imagePaths),
            RequestRepository.decodePathList(original.documentPaths), quotedExcerpt = question.excerpt)
    }

    private suspend fun saveSlot(slot: String?) {
        draftStore.save(slot, input.value, photos.value, documents.value, quotedExcerpt.value)
    }

    private fun editMetaSlot(id: String) = id + "__editing"
    private fun editDraftSlot(id: String, question: String) = id + "__edit__" + question
    private fun branchDraftSlot(id: String, tip: String?) = id + "__path__" + (tip ?: "root")

    private suspend fun normalDraftSlot(id: String): String {
        val all = conversationRepository.messages(id)
        val branched = all.any { it.parentMessageId != null } &&
            all.filter { it.role == "user" }.groupBy { it.parentMessageId }.values.any { it.size > 1 }
        return if (branched) branchDraftSlot(id, conversationRepository.visibleMessages(id).lastOrNull()?.id) else id
    }

    private fun showDraft(draft: DraftStore.Draft?) {
        input.value = draft?.text.orEmpty()
        quotedExcerpt.value = draft?.quotedExcerpt
        photos.value = draft?.photoPaths.orEmpty().take(CaptureStore.MAX_PHOTOS)
        documents.value = draft?.documentPaths.orEmpty()
        markEdited()
    }

    fun editQuestion(questionId: String) {
        val id = conversationId.value ?: return
        if (submitting.value || switchingBranch.value || importingPhotos.value || editing.value != null) return
        switchingBranch.value = true
        scope.launch {
            try {
                draftReady.await()
                val path = conversationRepository.visibleMessages(id)
                val original = path.firstOrNull { it.id == questionId && it.role == "user" } ?: return@launch
                saveSlot(draftSlot)
                // A first edit creates the first fork, so also park a legacy conversation draft by its old tip.
                saveSlot(branchDraftSlot(id, path.lastOrNull()?.id))
                val editSlot = editDraftSlot(id, questionId)
                val draft = draftStore.load(editSlot) ?: originalDraft(original)
                draftStore.save(editSlot, draft.text, draft.photoPaths, draft.documentPaths, draft.quotedExcerpt)
                draftStore.save(editMetaSlot(id), questionId, emptyList())
                editing.value = original
                draftSlot = editSlot
                showDraft(draft)
                notice.value = null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice.value = e.message ?: localizedText.text(R.string.ui_could_not_load_original_input_try_again_2efa5) }
            finally { switchingBranch.value = false }
        }
    }

    fun cancelEditing() {
        val id = conversationId.value ?: return
        val original = editing.value ?: return
        if (submitting.value || switchingBranch.value || importingPhotos.value) return
        switchingBranch.value = true
        scope.launch {
            try {
                val next = normalDraftSlot(id)
                val draft = draftStore.load(next)
                draftStore.clear(editMetaSlot(id))
                draftStore.clear(editDraftSlot(id, original.id))
                editing.value = null
                draftSlot = next
                showDraft(draft)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice.value = e.message ?: localizedText.text(R.string.ui_could_not_close_edit_draft_try_again_54494) }
            finally { switchingBranch.value = false }
        }
    }

    fun switchVersion(questionId: String) {
        val id = conversationId.value ?: return
        if (submitting.value || switchingBranch.value || importingPhotos.value || editing.value != null) return
        switchingBranch.value = true
        scope.launch {
            try {
                draftReady.await()
                saveSlot(draftSlot)
                conversationRepository.selectBranch(id, questionId)
                val next = normalDraftSlot(id)
                val draft = draftStore.load(next)
                draftSlot = next
                showDraft(draft)
                notice.value = null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice.value = e.message ?: localizedText.text(R.string.ui_could_not_switch_version_try_again_25270) }
            finally { switchingBranch.value = false }
        }
    }

    fun markEdited() {
        draftRestored = true
        editRevision++
    }

    suspend fun persistCurrent() {
        draftStore.persist(reserveCurrent())
    }

    private fun reserveCurrent() =
        draftStore.reserveSave(draftSlot, input.value, photos.value, documents.value, selectedMode.value, quotedExcerpt.value)

    /** 同步 reserve、异步 persist：乱序落盘也只认最新一次编辑（见 DraftStore）。 */
    fun saveDraft() {
        markEdited()
        val reservation = reserveCurrent()
        scope.launch {
            try {
                draftStore.persist(reservation)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice.value = localizedText.text(R.string.ui_could_not_save_draft_send_it_before_leaving_abaf0)
            }
        }
    }

    /**
     * 消费「发送时那份输入」。序号没变 ⇒ 清空输入框、待发照片和发送时所在的草稿槽；
     * 序号变了（提交期间又打了字 / 加了图）⇒ 保留新编辑，新题目还要把它从「新题目」槽挪到真实会话槽。
     */
    suspend fun consumeDraft(targetId: String, revisionAtSend: Long,
                                    slotAtSend: String?, editAtSend: MessageEntity?) {
        // Reserve clearing before suspending; any later keystroke supersedes this reservation.
        val clearReservation = if (editRevision == revisionAtSend) draftStore.reserveSave(slotAtSend, "", emptyList()) else null
        if (editRevision == revisionAtSend) {
            input.value = ""
            quotedExcerpt.value = null
            photos.value = emptyList()
            documents.value = emptyList()
        } else if (quotedExcerpt.value != null) {
            // Typing is allowed during submit, but changing the quote is not. Keep
            // the new draft text without carrying the already-sent excerpt forward.
            quotedExcerpt.value = null
            saveDraft()
        }
        try {
            val nextSlot = normalDraftSlot(targetId)
            draftSlot = nextSlot
            val unchanged = editRevision == revisionAtSend
            val moveReservation = if (!unchanged && slotAtSend != nextSlot)
                draftStore.reserveSave(nextSlot, input.value, photos.value, documents.value, quotedExcerpt = quotedExcerpt.value) else null
            val oldSlotReservation = if (!unchanged && slotAtSend != nextSlot) draftStore.reserveSave(slotAtSend, "", emptyList()) else clearReservation
            if (editAtSend != null) {
                editing.value = null
                draftStore.clear(editMetaSlot(targetId))
                // The pre-edit ordinary draft was parked under its old branch tip.
                if (nextSlot != targetId) draftStore.clear(targetId)
            }
            moveReservation?.let { draftStore.persist(it) }
            oldSlotReservation?.let { draftStore.persist(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            notice.value = localizedText.text(R.string.ui_draft_could_not_be_removed_and_may_reappear_next_time_ecfaf)
        }
    }
}

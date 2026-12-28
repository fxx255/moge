package com.moge.app.ui.solve

import com.moge.app.R
import com.moge.app.core.LocalizedText
import com.moge.app.data.db.ConversationRepository
import com.moge.app.data.image.PhotoCropEdit
import com.moge.app.domain.ConversationMode
import com.moge.app.runtime.QuestionPhotoPreparation
import com.moge.app.ui.capture.CaptureStore
import com.moge.app.ui.components.PhotoArrivals
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The photo/document queues belong to this page, not to an application-scoped generation. */
internal class SolveAttachmentCoordinator(
    private val scope: CoroutineScope,
    private val drafts: SolveDraftCoordinator,
    private val conversationId: StateFlow<String?>,
    private val submitting: StateFlow<Boolean>,
    private val notice: MutableStateFlow<String?>,
    private val conversationRepository: ConversationRepository,
    private val captureStore: CaptureStore,
    private val photoPreparation: QuestionPhotoPreparation,
    private val localizedText: LocalizedText,
) {
    private val photoPasteMutex = Mutex()
    private var pendingPhotoPastes = 0
    private val documentImportMutex = Mutex()

    /** Merge an imported batch into the live branch draft, then persist before acknowledging it. */
    suspend fun acceptSharedImages(share: com.moge.app.runtime.SharedImages) {
        drafts.draftReady.await()
        check(!submitting.value && !drafts.switchingBranch.value && !drafts.importingPhotos.value) { "输入正在处理，请稍后重试" }
        val added = share.photoPaths.filterNot { it in drafts.photos.value }
        require(drafts.photos.value.size + added.size <= CaptureStore.MAX_PHOTOS) {
            "当前输入最多容纳 ${CaptureStore.MAX_PHOTOS} 张图片，请移除部分图片或选择新对话"
        }
        // A failed disk write may be retried while this ViewModel retains its updated input.
        if (added.isNotEmpty()) {
            drafts.photos.value = drafts.photos.value + added
            if (share.text.isNotBlank()) drafts.input.value = listOf(drafts.input.value, share.text).filter(String::isNotBlank).joinToString("\n")
            PhotoArrivals.markNew(added)
            drafts.markEdited()
            preparePhotos(added)
        }
        drafts.persistCurrent()
    }

    /** Import originals as document attachments; never modify the question text. */
    fun importDocument(uri: android.net.Uri) {
        if (drafts.switchingBranch.value || submitting.value) return
        pendingPhotoPastes++
        drafts.importingPhotos.value = true
        scope.launch {
            try {
                val path = captureStore.importDocument(uri)
                importDocuments(listOf(path))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice.value = e.message ?: localizedText.text(R.string.ui_document_import_failed_cce10)
            } finally {
                pendingPhotoPastes--
                drafts.importingPhotos.value = pendingPhotoPastes > 0
            }
        }
    }

    suspend fun importDocuments(paths: List<String>) {
        if (paths.isEmpty()) return
        documentImportMutex.withLock {
            val remaining = com.moge.app.data.document.DocumentStore.MAX_ATTACHMENTS - drafts.documents.value.size
            drafts.documents.value = (drafts.documents.value + paths.take(remaining.coerceAtLeast(0))).distinct()
            drafts.saveDraft()
            if (paths.size > remaining) notice.value = localizedText.text(R.string.ui_up_to_8_documents_at_a_time_a5950)
        }
    }

    fun removeDocument(path: String) {
        if (drafts.switchingBranch.value) return
        drafts.documents.value = drafts.documents.value.filterNot { it == path }
        drafts.saveDraft()
    }

    /** 追问拍照的目标文件（落在私有 photos 目录，裁剪原地改写）。 */
    fun newCameraFile(): File = captureStore.newCameraFile()

    /** Resolve saved chat mode from storage even if the first UI snapshot has not arrived. */
    private suspend fun currentConversationMode(): ConversationMode {
        drafts.draftReady.await()
        val id = conversationId.value ?: return drafts.selectedMode.value
        val conversation = conversationRepository.getConversation(id) ?: return drafts.selectedMode.value
        return ConversationMode.fromName(conversation.conversationMode)
    }

    fun resolveConversationMode(onReady: (ConversationMode) -> Unit) {
        scope.launch {
            try {
                onReady(currentConversationMode())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice.value = localizedText.text(R.string.ui_could_not_read_conversation_mode_try_again_later_801de)
            }
        }
    }

    /** 追问时从相册选的图：复制进私有目录后交给页面逐张裁剪。 */
    fun importPicked(uris: List<android.net.Uri>, onImported: (List<String>) -> Unit) {
        if (uris.isEmpty() || drafts.switchingBranch.value || submitting.value) return
        val room = CaptureStore.MAX_PHOTOS - drafts.photos.value.size
        if (room <= 0) {
            notice.value = localizedText.text(R.string.ui_up_to_1_s_photos_per_question_5ed3f, CaptureStore.MAX_PHOTOS)
            return
        }
        pendingPhotoPastes++
        drafts.importingPhotos.value = true
        scope.launch {
            try {
                val imported = captureStore.importFromGallery(uris.take(room))
                onImported(imported)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice.value = e.message ?: localizedText.text(R.string.ui_could_not_import_photo_72b85)
            } finally {
                pendingPhotoPastes--
                drafts.importingPhotos.value = pendingPhotoPastes > 0
            }
        }
    }

    /** Paste directly into the draft, without interrupting typing with a crop dialog. */
    fun pasteImages(uris: List<android.net.Uri>) {
        if (uris.isEmpty() || drafts.switchingBranch.value) return
        if (submitting.value) {
            notice.value = localizedText.text(R.string.ui_sending_paste_images_after_it_finishes_61fac)
            return
        }
        pendingPhotoPastes++
        drafts.importingPhotos.value = true
        scope.launch {
            try {
                photoPasteMutex.withLock {
                    drafts.draftReady.await()
                    var failures = 0
                    var overLimit = false
                    for (uri in uris.distinct()) {
                        if (drafts.photos.value.size >= CaptureStore.MAX_PHOTOS) {
                            overLimit = true
                            break
                        }
                        try {
                            val path = captureStore.importPastedPhoto(uri)
                            // A returning camera result may have used the last slot while copying.
                            if (drafts.photos.value.size < CaptureStore.MAX_PHOTOS) addPhotos(listOf(path))
                            else {
                                captureStore.discard(listOf(path))
                                overLimit = true
                                break
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failures++
                        }
                    }
                    if (failures > 0 || overLimit) notice.value = listOfNotNull(
                        if (failures > 0) localizedText.text(R.string.ui_could_not_paste_1_s_images_copy_them_again_a6645, failures) else null,
                        if (overLimit) localizedText.text(R.string.ui_up_to_1_s_photos_per_question_extras_were_not_added_a6a5d, CaptureStore.MAX_PHOTOS) else null,
                    ).joinToString("；")
                }
            } finally {
                pendingPhotoPastes--
                drafts.importingPhotos.value = pendingPhotoPastes > 0
            }
        }
    }

    /** Use the persisted conversation mode for both prewarming and accepting a crop. */
    suspend fun onPhotoCropStarted(path: String) {
        try {
            photoPreparation.beginCrop(path, currentConversationMode())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Optional prewarming must not prevent opening the crop editor.
        }
    }
    fun onPhotoCropClosed(path: String) = photoPreparation.endCrop(path)
    suspend fun savePhotoCrop(path: String, edit: PhotoCropEdit) = photoPreparation.saveCrop(path, currentConversationMode(), edit)

    /** 裁剪界面「取消」：这张不要了。 */
    fun discardPhoto(path: String) {
        scope.launch {
            try {
                captureStore.discard(listOf(path))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Unreferenced files are retried by the scheduled attachment janitor.
            }
        }
    }

    /** 追问时拍的 / 选的照片：裁剪完成后加入待发列表，超过上限的部分丢弃并提示。 */
    fun addPhotos(paths: List<String>) {
        if (paths.isEmpty()) return
        val room = CaptureStore.MAX_PHOTOS - drafts.photos.value.size
        if (room <= 0) {
            notice.value = localizedText.text(R.string.ui_up_to_1_s_photos_per_question_5ed3f, CaptureStore.MAX_PHOTOS)
            return
        }
        if (paths.size > room) notice.value = localizedText.text(R.string.ui_up_to_1_s_photos_per_question_extras_were_not_added_a6a5d, CaptureStore.MAX_PHOTOS)
        val added = paths.take(room)
        PhotoArrivals.markNew(added)
        drafts.photos.value = drafts.photos.value + added
        drafts.saveDraft()
        preparePhotos(added)
    }

    /** Capture ownership before suspension; native work belongs to the application runtime. */
    fun preparePhotos(paths: List<String>) {
        if (paths.isEmpty()) return
        val owner = conversationId.value
        val newMode = drafts.selectedMode.value
        scope.launch {
            try {
                val mode = owner?.let { conversationRepository.getConversation(it) }
                    ?.let { ConversationMode.fromName(it.conversationMode) } ?: newMode
                photoPreparation.enqueue(paths, mode)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Optional presentation work never blocks adding or sending the originals.
            }
        }
    }

    fun removePhoto(path: String) {
        if (drafts.switchingBranch.value) return
        if (path !in drafts.photos.value) return
        drafts.photos.value = drafts.photos.value - path
        drafts.saveDraft()
    }
}

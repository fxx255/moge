package com.moge.app.data.db

import com.moge.app.core.IoDispatcher
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** A favorite is a snapshot, not an alias of the original answer. */
sealed interface FigureOwner {
    data class Answer(val messageId: String) : FigureOwner
    data class Notebook(val entryId: String) : FigureOwner
}

internal class FigureRevisionRepository @Inject constructor(
    private val conversation: ConversationDao,
    private val notebook: NotebookDao,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    /**
     * Switch one reference rather than overwriting a content-addressed ledger.
     * Blank placeholders and duplicate figures must retain their slot numbers.
     * Compare-and-set also protects regeneration/deletion while the editor is open.
     */
    suspend fun replace(owner: FigureOwner, pages: List<String>, page: Int, replacement: String): Boolean =
        withContext(io) {
            if (replacement.isBlank() || page !in pages.indices) return@withContext false
            val raw = when (owner) {
                is FigureOwner.Answer -> conversation.getMessage(owner.messageId)?.takeIf { it.role == "assistant" }?.imagePaths
                is FigureOwner.Notebook -> notebook.getEntry(owner.entryId)?.figurePaths
            } ?: return@withContext false
            val paths = RequestRepository.decodePathListStrict(raw).toMutableList()
            val indices = paths.indices.filter { paths[it].isNotBlank() }
            if (indices.map { paths[it] } != pages) return@withContext false
            paths[indices[page]] = replacement
            val updated = RequestRepository.encodePathList(paths)
            when (owner) {
                is FigureOwner.Answer -> conversation.replaceFigurePaths(owner.messageId, raw, updated)
                is FigureOwner.Notebook -> notebook.replaceFigurePaths(owner.entryId, raw, updated)
            } == 1
        }
}

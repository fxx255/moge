package com.moge.app.ui.viewer

import androidx.lifecycle.ViewModel
import com.moge.app.data.db.FigureOwner
import com.moge.app.data.db.FigureRevisionRepository
import com.moge.app.data.figure.StoredFigureResolver
import com.moge.app.data.parse.ReplyFigure
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Local-only editor. No model, request service or generation state is involved. */
@HiltViewModel
internal class FigureViewerViewModel @Inject constructor(
    private val store: StoredFigureResolver,
    private val revisions: FigureRevisionRepository,
) : ViewModel() {
    suspend fun read(path: String): ReplyFigure? = withContext(Dispatchers.IO) {
        try { store.readSpec(path) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null } // The bitmap remains usable without its sidecar.
    }

    suspend fun apply(
        owner: FigureOwner, pages: List<String>, page: Int, dark: Boolean, edited: ReplyFigure,
    ): String = withContext(Dispatchers.IO) {
        val old = checkNotNull(store.readSpec(pages[page]))
        require(old::class == edited::class)
        val path = checkNotNull(store.cache(edited, dark))
        currentCoroutineContext().ensureActive()
        // Never point the message at an uncached/partial render that cannot be
        // reconstructed when switching appearance or clearing PNGs.
        check(store.readSpec(path) == edited)
        check(revisions.replace(owner, pages, page, path))
        path
    }
}

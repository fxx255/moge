package com.moge.app.ui.viewer

import com.moge.app.data.figure.FigurePathResolver
import com.moge.app.imaging.FigurePaper
import kotlinx.coroutines.CancellationException
import android.content.Context
import android.graphics.Bitmap
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.domain.plot.plotHeight
import com.moge.app.ui.export.ExportFiles
import com.moge.app.ui.figure.DiagramRenderer
import com.moge.app.ui.figure.PlotBitmapRenderer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal suspend fun FigurePathResolver.readExportSpec(path: String): ReplyFigure? = withContext(Dispatchers.IO) {
    try { readSpec(path) }
    catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { null }
}

/** A separate print-resolution render, not a screen capture or scaled thumbnail. */
internal suspend fun <T> withFigurePng(
    context: Context, figure: ReplyFigure, paper: FigurePaper, sharing: Boolean, action: suspend (String) -> T,
): T {
    val files = ExportFiles.create(context)
    try {
        val file = withContext(Dispatchers.IO) {
            val image = try {
                renderFigure(figure, paper, 2400)
            } catch (_: OutOfMemoryError) {
                // A local rerender is safe; sharing/saving is still called exactly once.
                currentCoroutineContext().ensureActive()
                renderFigure(figure, paper, 1600)
            }
            try {
                currentCoroutineContext().ensureActive()
                File(files.directory, "Moge-figure.png").also { target ->
                    target.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    check(target.length() > 0)
                }
            } finally { image.recycle() }
        }
        val result = action(file.absolutePath)
        if (sharing) files.retainForSharing()
        return result
    } finally { files.close() }
}

private fun renderFigure(figure: ReplyFigure, paper: FigurePaper, width: Int): Bitmap = when (figure) {
    is ReplyFigure.Plot -> {
        val theme = PlotBitmapRenderer.Theme.forPaper(paper)
        PlotBitmapRenderer(width / 420f, theme).render(figure.spec, width, figure.spec.plotHeight(width))
    }
    is ReplyFigure.Diagram -> DiagramRenderer.render(figure.spec, width, width, paper, fitCanvas = true)
    ReplyFigure.Missing -> error("Missing figure")
}

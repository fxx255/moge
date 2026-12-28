package com.moge.app.ui.viewer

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

/** A separate print-resolution render, not a screen capture or scaled thumbnail. */
internal suspend fun <T> withFigurePng(
    context: Context, figure: ReplyFigure, dark: Boolean, sharing: Boolean, action: suspend (String) -> T,
): T {
    val files = ExportFiles.create(context)
    try {
        val file = withContext(Dispatchers.IO) {
            val image = try {
                renderFigure(figure, dark, 2400)
            } catch (_: OutOfMemoryError) {
                // A local rerender is safe; sharing/saving is still called exactly once.
                currentCoroutineContext().ensureActive()
                renderFigure(figure, dark, 1600)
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

private fun renderFigure(figure: ReplyFigure, dark: Boolean, width: Int): Bitmap = when (figure) {
    is ReplyFigure.Plot -> {
        val theme = if (dark) PlotBitmapRenderer.Theme.DARK else PlotBitmapRenderer.Theme.LIGHT
        PlotBitmapRenderer(width / 420f, theme).render(figure.spec, width, figure.spec.plotHeight(width))
    }
    is ReplyFigure.Diagram -> DiagramRenderer.render(figure.spec, width, width, dark, fitCanvas = true)
    ReplyFigure.Missing -> error("Missing figure")
}

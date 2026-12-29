package com.moge.app.ui.viewer

import com.moge.app.imaging.FigurePaper
import android.app.Application
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.domain.diagram.DiagramNode
import com.moge.app.domain.diagram.DiagramNodeShape
import com.moge.app.domain.diagram.DiagramSpec
import com.moge.app.domain.plot.PlotSpec
import com.moge.app.domain.plot.Series
import com.moge.app.ui.export.withExportProvider
import com.moge.app.ui.figure.PlotBitmapRenderer
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FigurePngTest {
    private val plot = ReplyFigure.Plot(PlotSpec(title = "f(x)", series = listOf(Series(expr = "sin(x)"))))
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun printResolutionBothPapersAndNoTemporaryCopiesAfterSave() = runBlocking {
        for (dark in listOf(false, true)) {
            val png = withFigurePng(context, plot, FigurePaper.classic(dark), false) { path ->
                val image = checkNotNull(BitmapFactory.decodeFile(path))
                try {
                    assertEquals(2400, image.width)
                    assertEquals(1584, image.height)
                    assertEquals(if (dark) PlotBitmapRenderer.Theme.DARK.background else Color.WHITE, image.getPixel(0, 0))
                    assertEquals("image/png", imageMimeType(path))
                } finally { image.recycle() }
                File(path)
            }
            assertFalse(png.exists())
            assertFalse(png.parentFile!!.exists())
        }
    }

    @Test fun successfulShareRetainsFileButAbortedSharesCleanUpAndRethrow() = runBlocking {
        val diagram = ReplyFigure.Diagram(DiagramSpec("模块", nodes = listOf(
            DiagramNode("node", "采样", DiagramNodeShape.BLOCK))))
        val png = withFigurePng(context, diagram, FigurePaper.LIGHT, true) { File(it) }
        assertTrue(png.length() > 0)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(png.path, bounds)
        assertTrue(maxOf(bounds.outWidth, bounds.outHeight) in 2399..2400)
        withExportProvider(context) { authority ->
            val intent = imageShareIntent(context, listOf(png.path))
            assertEquals(Intent.ACTION_SEND, intent.action)
            assertEquals("image/png", intent.type)
            assertEquals(1, intent.clipData!!.itemCount)
            val uri = intent.clipData!!.getItemAt(0).uri
            assertEquals(authority, uri.authority)
            assertEquals("answer_exports", uri.pathSegments.first())
            assertEquals(png.name, uri.lastPathSegment)
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0, intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        for (failure in listOf(CancellationException("cancel"), IllegalStateException("no target"))) {
            var file: File? = null
            val seen = runCatching {
                withFigurePng<Unit>(context, diagram, FigurePaper.DARK, true) {
                    file = File(it)
                    throw failure
                }
            }.exceptionOrNull()
            assertSame(failure, seen)
            assertFalse(requireNotNull(file).exists())
            assertTrue(png.isFile)
        }
    }
}

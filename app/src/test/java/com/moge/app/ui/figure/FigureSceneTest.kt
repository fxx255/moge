package com.moge.app.ui.figure

import com.moge.app.imaging.FigurePaper
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.PathMeasure
import com.moge.app.core.LatexEngine
import com.moge.app.data.parse.LiveFigureDraft
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.data.parse.previewModel
import com.moge.app.domain.plot.plotHeight
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FigureSceneTest {
    // Plain Application skips MogeApplication.onCreate; plot labels can be the first TeX user.
    @Before fun prepareMath() { LatexEngine.init(RuntimeEnvironment.getApplication()) }

    private fun model(json: String, type: String = "plot", complete: Boolean = false) =
        LiveFigureDraft(1, type, Json.parseToJsonElement(json).jsonObject, complete).previewModel()

    private val axes = """"title":"二次函数与直线","xRange":[-3,3],"y":{"min":-2,"max":6}"""
    private val samples = """{$axes,"series":[{"label":"y = x²","expr":"x^2"},{"label":"y = x + 2","expr":"x+2"},{"style":"marker","label":"A","points":[[-1,1]]},{"style":"marker","label":"B","points":[[2,4]]}],"shades":[{"lower":"x^2","upper":"x+2","x0":-1,"x1":2}]}"""

    @Test fun incompleteAxesCurvesAndEndpointsNeverLoosenFinalParsing() {
        val frame = model("{$axes}") as ReplyFigure.Plot
        assertEquals(-3.0, frame.spec.x.min!!, 0.0)
        assertTrue(frame.spec.series.isEmpty())
        assertNull(model("{$axes}", complete = true))
        val draft = model("""{$axes,"series":[{"expr":"sin(x)"},{"points":[[1,2],[2]]}]}""") as ReplyFigure.Plot
        assertEquals(2, draft.spec.series.size)
        assertEquals(listOf(1.0 to 2.0), draft.spec.series.last().points)
        val nodes = """{"nodes":[{"id":"1","label":"输入"},{"id":"2","label":"滤波器"},{"id":"3"}],"edges":[{"from":"1","to":"2"},{"from":"2","to":"3"}]}"""
        val diagram = model(nodes, "diagram") as ReplyFigure.Diagram
        assertEquals(2, diagram.spec.nodes.size)
        assertEquals(1, diagram.spec.edges.size)
        assertNull(model(nodes, "diagram", true))
        assertNull(model("{}", "mystery"))
    }

    @Test fun aGrowingPolylineAnimatesOnlyTheNewEdgesAndNeverRewindsItsFirstPoints() {
        val initial = InkTrack(100f, 400, samples = 3)
        assertEquals(.5f, initial.progress(300f), 0f)
        val same = initial.carry(300f, 3)
        assertEquals(.5f, same.progress(0f), 0f)
        val appended = same.carry(200f, 5)
        assertEquals(.5f, appended.progress(0f), 0f)
        assertTrue(appended.progress(75f) > .5f)
        assertEquals(1f, appended.progress(180f), 0f)
        assertEquals(0f, InkTrack(0f, 400, 1).carry(600f, 2).progress(0f), 0f)
    }

    @Test fun anUnevenlySampledLineNeitherErasesInkNorJumpsAheadOnAppend() {
        fun scene(xs: List<Int>): FigureScene {
            val points = xs.joinToString { "[$it,0.5]" }
            val plot = model("""{"xRange":[0,10],"yRange":[-1,1],"series":[{"points":[$points]}]}""")
            return plotScene((plot as ReplyFigure.Plot).spec, 960, 2f, PlotBitmapRenderer.Theme.LIGHT)
        }
        val a = Bitmap.createBitmap(960, 633, Bitmap.Config.ARGB_8888)
        val b = Bitmap.createBitmap(960, 633, Bitmap.Config.ARGB_8888)
        try {
            for (knot in listOf(1, 9)) {
                val drawn = FigurePlayback(scene(listOf(0, knot)), null, animated = false)
                val extended = FigurePlayback(scene(listOf(0, knot, 10)), drawn, animated = true)
                drawn.draw(Canvas(a), 960f, 633f)
                extended.draw(Canvas(b), 960f, 633f)
                val changed = difference(a, b)
                assertTrue("At x=$knot the new stroke must start at the previous tip ($changed px)", changed < 20)
            }
        } finally { a.recycle(); b.recycle() }
    }

    @Test fun constellationBoundariesDoNotStealTheFirstCurvesTimeline() {
        val plot = model("""{"xRange":[-3,3],"yRange":[-3,3],"series":[{"expr":"x/2"}],
            "voronoi":{"sites":[{"x":-1,"y":1},{"x":1,"y":1},{"x":0,"y":-1}],"highlight":"all"}}""")
        val parts = plotScene((plot as ReplyFigure.Plot).spec, 960, 2f, PlotBitmapRenderer.Theme.LIGHT).parts
        val strokes = parts.filter { it.phase == FigureScene.Phase.STROKE }
        assertTrue(strokes.size > 2)
        assertEquals(strokes.size, strokes.distinctBy { it.key }.size)
        assertEquals(1, strokes.count { it.key == "series:0" })
    }

    @Test fun penLiftsBetweenContoursInsteadOfDrawingAcrossUndefinedIntervals() {
        val path = Path().apply {
            moveTo(0f, 0f); lineTo(30f, 0f)
            moveTo(80f, 0f); lineTo(80f, 70f)
        }
        val nib = MeasuredStroke(path)
        assertTrue(nib.prefix(0f).isEmpty)
        val line = PathMeasure(nib.prefix(.6f), false)
        assertEquals(30f, line.length, .01f)
        assertTrue(line.nextContour())
        assertEquals(30f, line.length, .01f)
        assertFalse(line.nextContour())
        assertEquals(12f, PathMeasure(nib.prefix(.12f), false).length, .01f)
        assertSame(path, nib.prefix(1f))
    }

    @Test fun chartSceneReachesTheSameProjectionAsStoredPngInBothAppearances() {
        val plot = (model(samples, complete = true) as ReplyFigure.Plot).spec
        for (dark in listOf(false, true)) {
            val theme = if (dark) PlotBitmapRenderer.Theme.DARK else PlotBitmapRenderer.Theme.LIGHT
            val ink = plotScene(plot, 960, 2f, theme)
            assertEquals(listOf("series:0", "series:1"), ink.parts.filter { it.phase == FigureScene.Phase.STROKE }.map { it.key })
            val base = if (dark) "chalk" else "paper"
            val frame = draw(ink, "$base-0", 0)
            val partial = draw(ink, "$base-1", 1)
            val full = draw(ink, "$base-2", 2)
            val stored = PlotBitmapRenderer(2f, theme).render(plot, 960, plot.plotHeight(960))
            try {
                assertTrue("curves should be visible", difference(frame, partial) > 2_000)
                assertTrue("more ink and markers should appear", difference(partial, full) > 2_000)
                val error = difference(full, stored)
                assertTrue("last frame should agree with stored projection ($error pixels)", error < full.width * full.height / 100)
            } finally {
                frame.recycle(); partial.recycle(); full.recycle(); stored.recycle()
            }
        }
    }

    @Test fun legacyFrameCompositesTheSameLayersWithoutPaintingPastTheViewport() {
        val plot = (model(samples, complete = true) as ReplyFigure.Plot).spec
        val ink = FigurePlayback(plotScene(plot, 960, 2f, PlotBitmapRenderer.Theme.LIGHT), null, false)
        val buffer = LegacyInkBuffer()
        val target = Bitmap.createBitmap(1000, 700, Bitmap.Config.ARGB_8888)
        val expected = Bitmap.createBitmap(1000, 700, Bitmap.Config.ARGB_8888)
        try {
            for (width in listOf(960f, 960f, 550f)) {
                val height = (width * .66f).toInt().toFloat()
                target.eraseColor(0)
                expected.eraseColor(0)
                ink.draw(Canvas(expected), width, height)
                buffer.draw(Canvas(target), width, height, ink)
                assertEquals(0, difference(expected, target))
                assertEquals(0, target.getPixel(width.toInt(), 5))
            }
        } finally { target.recycle(); expected.recycle() }
    }

    @Test fun diagramNodesRoutesAndLabelsAreIndependentlyDrawable() {
        val spec = model("""{"title":"信号处理链路","nodes":[{"id":"in","label":"输入","shape":"io"},{"id":"b","label":"低通滤波器"},{"id":"d","label":"采样保持"},{"id":"out","label":"输出","shape":"io"}],"edges":[{"from":"in","to":"b"},{"from":"b","to":"d","label":"x(t)"},{"from":"d","to":"out"}]}""", "diagram", true) as ReplyFigure.Diagram
        val ink = DiagramRenderer.scene(spec.spec, FigurePaper.LIGHT)
        assertTrue(ink.wide)
        assertEquals(3, ink.parts.count { it.phase == FigureScene.Phase.STROKE })
        assertEquals(4, ink.parts.count { it.phase == FigureScene.Phase.NODE })
        val nodes = draw(ink, "diagram-0", 0)
        val partial = draw(ink, "diagram-1", 1)
        val full = draw(ink, "diagram-2", 2)
        try {
            assertTrue(difference(nodes, partial) > 25)
            assertTrue(difference(partial, full) > 25)
        } finally { nodes.recycle(); partial.recycle(); full.recycle() }
    }

    private fun draw(scene: FigureScene, name: String, step: Int): Bitmap {
        val image = Bitmap.createBitmap(scene.width.toInt(), scene.height.toInt(), Bitmap.Config.ARGB_8888)
        scene.draw(Canvas(image), scene.width, scene.height) { part ->
            when (part.phase) {
                FigureScene.Phase.FRAME, FigureScene.Phase.NODE -> 1f
                FigureScene.Phase.LABEL -> if (step == 2) 1f else 0f
                else -> step / 2f
            }
        }
        val output = File("build/ui-preview/ink/$name.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return image
    }

    private fun difference(left: Bitmap, right: Bitmap): Int {
        fun pixels(source: Bitmap) = IntArray(source.width * source.height).also {
            source.getPixels(it, 0, source.width, 0, 0, source.width, source.height)
        }
        val a = pixels(left)
        val b = pixels(right)
        return a.indices.count { a[it] != b[it] }
    }
}

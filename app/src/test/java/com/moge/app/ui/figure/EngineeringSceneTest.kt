package com.moge.app.ui.figure

import com.moge.app.imaging.FigurePaper
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.PathMeasure
import android.graphics.RectF
import com.moge.app.data.figure.PlotImageStore
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.data.parse.ReplyParser
import com.moge.app.domain.plot.*
import com.moge.app.ui.viewer.withFigurePng
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EngineeringSceneTest {
    private val cases = linkedMapOf(
        "01-discrete" to """{"title":"离散系统 · 共轭极点","poleZero":{"domain":"z","zeros":[[-1,0],[1,0]],"poles":[[0.48,0.36],[0.48,-0.36],[-1.25,0]],"roc":{"min":0.6,"max":1.25}}}""",
        "02-laplace" to """{"title":"连续系统 · 二重极点","poleZero":{"domain":"s","zeros":[[-3,0]],"poles":[[-1,0],[-1,0],[-2,2],[-2,-2]],"roc":{"min":-1}}}""",
        "03-bode" to """{"title":"双极点低通滤波器","x":{"min":0.1,"max":10000},"bode":{"unit":"rad/s","gainDb":20,"poles":[10,100]}}""",
        "04-measured" to """{"title":"幅相响应 · 测量值","bode":{"unit":"Hz","samples":[[10,0,-5.7],[20,-0.2,-11.3],[50,-0.95,-26.5],[100,-3.01,-45],[200,-7,-63.4],[500,-14.15,-78.6],[1000,-20.03,-84.29]],"breaks":[100],"slopes":[0,-20]}}""",
        "05-timing" to """{"title":"同步寄存器 · 上升沿采样","timing":{"unit":"ns","step":5,"signals":[{"name":"CLK","levels":"010101010101"},{"name":"EN","levels":"001111111000"},{"name":"D[7:0]","values":["X","X","0x2A","0x2A","0x2A","0x2A","0xB4","0xB4","0xB4","Z","Z","Z"]},{"name":"Q[7:0]","values":["0x00","0x00","0x00","0x2A","0x2A","0x2A","0x2A","0xB4","0xB4","0xB4","0xB4","0xB4"]},{"name":"BUSY","levels":"X001110110ZZ"}],"markers":[{"index":3,"signal":"CLK","label":"采样 A"},{"index":7,"signal":"CLK","label":"采样 B"},{"index":9,"signal":"EN","label":"禁止写入"}]}}""",
    )
    private val context get() = RuntimeEnvironment.getApplication()
    private fun spec(json: String) = ReplyParser.parsePlot(Json.parseToJsonElement(json).jsonObject, mutableListOf())
    private fun save(bitmap: Bitmap, path: String) {
        val output = File("build/ui-preview/engineering/$path.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun daylightAndChalkMatchTheLastFrameOfEveryEngineeringPlot() {
        for ((name, raw) in cases) for (dark in listOf(false, true)) {
            val model = spec(raw)
            val theme = if (dark) PlotBitmapRenderer.Theme.DARK else PlotBitmapRenderer.Theme.LIGHT
            val scene = plotScene(model, 1200, 3f, theme)
            val width = 1200
            val height = model.plotHeight(width)
            assertTrue(scene.parts.any { it.phase == FigureScene.Phase.STROKE })
            assertEquals(scene.parts.size, scene.parts.map { it.key }.distinct().size)
            val expected = PlotBitmapRenderer(3f, theme).render(model, width, height)
            val actual = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                scene.draw(Canvas(actual), width.toFloat(), height.toFloat()) {
                    when (it.phase) {
                        FigureScene.Phase.FRAME, FigureScene.Phase.FILL -> 1f
                        FigureScene.Phase.STROKE -> .52f
                        else -> 0f
                    }
                }
                assertFalse(expected.sameAs(actual))
                if (!dark) save(actual, "partial-$name")
                scene.draw(Canvas(actual), width.toFloat(), height.toFloat()) { 1f }
                assertTrue(name, expected.sameAs(actual))
                assertEquals(theme.background, actual.getPixel(0, 0))
                save(actual, name + if (dark) "-night" else "-day")
            } finally { actual.recycle(); expected.recycle() }
        }
    }

    @Test fun zoomKeepsDistinctTicksAndClipsTheTraceInsteadOfMovingTheCrossing() {
        assertEquals("10000.125", axisNumber(10000.125, 10))
        assertEquals("1.2e-5", axisNumber(.000012))
        val ticks = List(6) { 1.000001 + it * .000000002 }
        assertEquals(6, tickLabels(ticks).distinct().size)
        val panel = PlotPanel(RectF(0f, 0f, 1000f, 300f), 0.0, 1.0, -.00001, .00001)
        val xs = listOf(0.0, .5, 1.0)
        val path = panel.trace(xs, listOf(-10.0, 90.0, -10.0))
        val measure = PathMeasure(path, false)
        val point = FloatArray(2)
        assertTrue(measure.getPosTan(150f, point, null))
        assertEquals(50f, point[0], .001f)
        assertTrue(measure.nextContour())
        assertTrue(measure.getPosTan(150f, point, null))
        assertEquals(950f, point[0], .001f)
        assertFalse(measure.nextContour())
        assertTrue(panel.trace(xs, listOf(-3.0, -2.0, -1.0)).isEmpty)
    }

    @Test fun measuredTraceResumesByVisibleLengthEvenWhenTheFirstSegmentIsClippedAway() {
        val panel = PlotPanel(RectF(0f, 0f, 1000f, 300f), 0.0, 1.0, -1.0, 1.0)
        val lengths = SampleLengths(4)
        panel.trace(listOf(0.0, .2, .6, 1.0), listOf(-2.0, -2.0, 0.0, 0.0), lengths)
        assertEquals(0f, lengths.fraction(2)!!, 0f)
        // The visible diagonal is 200 px wide by 150 px tall, followed by 400 px.
        assertEquals(250f / 650f, lengths.fraction(3)!!, .0001f)
        assertEquals(1f, lengths.fraction(4)!!, 0f)
    }

    @Test fun magnifiedUnitCircleKeepsRocAndMultiplicityWithoutMeasuringTheOffscreenPerimeter() {
        val theme = PlotBitmapRenderer.Theme.LIGHT
        val delta = 1e-6
        for ((i, root) in listOf(1.0 to 0.0, -1.0 to 0.0, 0.0 to 1.0, 0.0 to -1.0).withIndex()) {
            val (x, y) = root
            val model = PlotSpec(
                title = "局部放大 · 二重极点",
                x = Axis(min = x - delta, max = x + delta),
                y = Axis(min = y - delta, max = y + delta),
                poleZero = PoleZeroSpec("z", poles = listOf(listOf(x, y), listOf(x, if (y == 0.0) -0.0 else y)),
                    roc = ConvergenceRegion(min = 1.0)),
            )
            val scene = engineeringScene(model, theme)
            assertEquals(1, scene.parts.count { it.key.startsWith("order:p:") })
            val bitmap = Bitmap.createBitmap(1000, 840, Bitmap.Config.ARGB_8888)
            try {
                scene.draw(Canvas(bitmap), 1000f, 840f) { if (it.key == "roc") 1f else 0f }
                val dx = (x * 160).toInt()
                val dy = (y * -160).toInt()
                assertEquals(theme.background, bitmap.getPixel(403 - dx, 442 - dy))
                assertNotEquals(theme.background, bitmap.getPixel(403 + dx, 442 + dy))
                scene.draw(Canvas(bitmap), 1000f, 840f) { 1f }
                if (i == 0) save(bitmap, "zoom-plane")
            } finally { bitmap.recycle() }
        }
    }

    @Test fun crowdedTimingEdgesKeepAnIndexedLegendInsteadOfCollidingLabels() {
        val timing = TimingSpec(step = .25, signals = listOf(
            TimingSignal("CLK", "01".repeat(16)),
            TimingSignal("DATA", values = List(32) { "0x" + (it + 16).toString(16).uppercase() }),
            TimingSignal("EN", "0000" + "1".repeat(24) + "0000"),
        ), markers = listOf(
            TimingMarker(0, "复位"),
            TimingMarker(4, "总线使能", "EN"),
            TimingMarker(5, "采样起点", "CLK"),
            TimingMarker(6, "下降沿", "CLK"),
            TimingMarker(27, "最后一个有效数据", "CLK"),
            TimingMarker(28, "结束传输", "EN"),
            TimingMarker(32, "等待确认"),
        ))
        val plain = PlotSpec(timing = timing.copy(markers = emptyList()))
        val model = plain.copy(title = "高速总线 · 逐拍采样", timing = timing)
        assertTrue(model.plotHeight(1000) - plain.plotHeight(1000) >= 200)
        val bitmap = PlotBitmapRenderer(3f, PlotBitmapRenderer.Theme.LIGHT)
            .render(model, 1600, model.plotHeight(1600))
        try { save(bitmap, "dense-timing") } finally { bitmap.recycle() }
    }

    @Test fun embedsInAnotherCanvasWithoutChangingTheSurroundingPaper() {
        val bitmap = Bitmap.createBitmap(660, 660, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val paper = 0xffe5e2da.toInt()
            canvas.drawColor(paper)
            canvas.translate(30f, 30f)
            val transform = canvas.saveCount
            PlotBitmapRenderer(2f, PlotBitmapRenderer.Theme.LIGHT)
                .drawAll(canvas, spec(cases.getValue("03-bode")), 600f, 564f)
            assertEquals(transform, canvas.saveCount)
            for ((x, y) in listOf(29 to 29, 630 to 30, 30 to 594, 636 to 636)) {
                assertEquals(paper, bitmap.getPixel(x, y))
            }
            assertEquals(0xffffffff.toInt(), bitmap.getPixel(31, 31))
        } finally { bitmap.recycle() }
    }

    @Test fun ledgerSurvivesClearingPngCacheAndCanRestoreDarkOrPrintResolution() = runBlocking {
        val store = PlotImageStore(context)
        for ((_, raw) in cases) {
            val model = spec(raw)
            val path = requireNotNull(store.render(model, false))
            assertEquals(model, store.readSpec(path))
            assertTrue(File(path).delete())
            val dark = requireNotNull(store.resolve(path, true))
            assertNotEquals(path, dark)
            assertEquals(model, store.readSpec(dark))
            val restored = requireNotNull(BitmapFactory.decodeFile(dark))
            try {
                assertEquals(PlotBitmapRenderer.Theme.DARK.background, restored.getPixel(0, 0))
                assertEquals(model.plotHeight(restored.width), restored.height)
            } finally { restored.recycle() }
            assertEquals(path, store.resolve(dark, false))
            assertTrue(File(path).isFile)
            withFigurePng(context, ReplyFigure.Plot(model), paper = FigurePaper.LIGHT, sharing = false) { png ->
                val file = File(png)
                assertTrue(file.length() > 2000)
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(png, options)
                assertEquals(2400, options.outWidth)
                assertEquals(model.plotHeight(2400), options.outHeight)
            }
        }
    }
}

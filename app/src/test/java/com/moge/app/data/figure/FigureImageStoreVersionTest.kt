package com.moge.app.data.figure

import com.moge.app.imaging.FigurePaper
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.moge.app.domain.diagram.DiagramNode
import com.moge.app.domain.diagram.DiagramNodeShape
import com.moge.app.domain.diagram.DiagramSpec
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FigureImageStoreVersionTest {
    private val root = ApplicationProvider.getApplicationContext<Application>().cacheDir
    private val spec = DiagramSpec("cached", listOf(DiagramNode("block", "LPF", DiagramNodeShape.BLOCK)), emptyList())
    private inner class Store(version: String, private val fail: Boolean = false) : FigureImageStore<DiagramSpec>(
        { root }, "version-test", "diagram", DiagramSpec.serializer(), version,
    ) {
        var draws = 0
        override fun describe(spec: DiagramSpec) = spec.title
        override fun draw(spec: DiagramSpec, paper: FigurePaper): Bitmap {
            check(!fail) { "render failed" }
            draws++
            return Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        }
    }

    @Test fun `old message paths refresh both themes once and retain their version records`() {
        val old = Store("old")
        val path = old.render(spec, false)!!
        val darkPath = old.resolve(path, true)!!
        val updated = Store("updated")
        assertEquals(path, updated.resolve(path, false))
        assertEquals(darkPath, updated.resolve(path, true))
        assertEquals(2, updated.draws)
        repeat(3) { updated.resolve(path, false); updated.resolve(path, true) }
        assertEquals(2, updated.draws)
        updated.dir().listFiles()!!.forEach { it.setLastModified(1L) }
        updated.retainOnly(setOf(File(path).name), 2L)
        assertTrue(updated.dir().listFiles()!!.count { it.extension == "version" } == 2)
        updated.resolve(path, false)
        assertEquals(2, updated.draws)
    }

    @Test fun variantsShareOneLedgerAndRemainRecoverableFromEitherFilename() {
        val store = Store("paper")
        val original = requireNotNull(store.render(spec, true))
        val orbit = FigurePaper.DARK.copy(background = 0xFF0F2039.toInt())
        val high = orbit.copy(enhanced = true)
        val themed = requireNotNull(store.resolve(original, orbit))
        val contrast = requireNotNull(store.resolve(themed, high))
        assertEquals(3, setOf(original, themed, contrast).size)
        assertEquals(themed, store.render(spec, orbit))
        assertEquals(original, store.resolve(themed, true))
        assertEquals(3, store.draws)
        store.dir().listFiles()!!.forEach { it.setLastModified(1L) }
        assertEquals(0L, store.retainOnly(setOf(File(themed).name), 2L))
        assertEquals(spec, store.readSpec(themed))
        assertTrue(store.clearPngs() > 0)
        assertEquals(themed, store.resolve(contrast, orbit))
        assertEquals(4, store.draws)
        assertTrue(store.retainOnly(emptySet(), Long.MAX_VALUE) > 0L)
        assertTrue(store.dir().listFiles()!!.isEmpty())
    }

    @Test fun renderingTheSameSpecRepairsAnInterruptedLedgerEvenOnAPngCacheHit() {
        val store = Store("revision")
        val path = requireNotNull(store.render(spec, false))
        val ledger = store.dir().listFiles()!!.single { it.extension == "json" }
        val original = ledger.readBytes()
        for (broken in listOf(original.copyOf(original.size / 2), ByteArray(original.size))) {
            ledger.writeBytes(broken)
            assertNull(store.readSpec(path))
            assertEquals(path, store.render(spec, false))
            assertArrayEquals(original, ledger.readBytes())
            assertEquals(spec, store.readSpec(path))
        }
        assertEquals(1, store.draws)
        assertTrue(store.clearPngs() > 0)
        assertTrue(File(requireNotNull(store.resolve(path, true))).isFile)
        assertEquals(2, store.draws)
        assertTrue(store.dir().listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun damagedPngDoesNotShadowTheSavedSpecOnReturnOrRegeneration() {
        val store = Store("revision")
        val light = File(requireNotNull(store.render(spec, false)))
        val dark = File(requireNotNull(store.resolve(light.path, true)))
        val original = dark.readBytes()
        for (damaged in listOf(original.copyOf(12), original.copyOf(original.size / 2),
            original.copyOf(original.size - 1), ByteArray(original.size))) {
            dark.writeBytes(damaged)
            assertEquals(dark.path, store.resolve(light.path, true))
            assertArrayEquals(original, dark.readBytes())
            dark.writeBytes(damaged)
            assertEquals(dark.path, store.render(spec, true))
            assertArrayEquals(original, dark.readBytes())
        }
        val draws = store.draws
        assertEquals(light.path, store.resolve(dark.path, false))
        assertEquals(dark.path, store.render(spec, true))
        assertEquals(draws, store.draws)
    }

    @Test fun `failed upgrade keeps original diagram readable`() {
        val path = Store("old").render(spec, false)!!
        val original = File(path).readBytes()
        assertEquals(path, Store("updated", fail = true).resolve(path, false))
        assertArrayEquals(original, File(path).readBytes())
    }
}

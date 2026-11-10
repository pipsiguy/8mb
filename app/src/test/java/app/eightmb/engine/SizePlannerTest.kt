package app.eightmb.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SizePlannerTest {
    private val mb = 1_000_000L
    private val target = 20 * mb

    private fun clip(seconds: Int, w: Int = 1920, h: Int = 1080, fps: Float = 30f, size: Long = 200 * mb) =
        Source(durationMs = seconds * 1000L, width = w, height = h, fps = fps, hasAudio = true, sizeBytes = size)

    @Test
    fun `a video already under the target is left alone`() {
        assertTrue(SizePlanner.fits(clip(10, size = 5 * mb), target))
        assertTrue(SizePlanner.fits(clip(10, size = target), target))
        assertFalse(SizePlanner.fits(clip(10, size = target + 1), target))
    }

    @Test
    fun `unknown source size is never treated as fitting`() {
        assertFalse(SizePlanner.fits(clip(10, size = 0), target))
    }

    @Test
    fun `planned bitrates land under the target for any length`() {
        for (seconds in listOf(3, 15, 60, 180, 600)) {
            val plan = SizePlanner.plan(clip(seconds), target)
            assertTrue("$seconds s -> ${plan.estimatedBytes}", plan.estimatedBytes <= target)
            assertTrue("$seconds s leaves headroom", plan.estimatedBytes <= target * 0.94)
        }
    }

    @Test
    fun `short clips keep full resolution`() {
        val plan = SizePlanner.plan(clip(20), target)
        assertEquals(1920, plan.width)
        assertEquals(1080, plan.height)
        assertEquals(128_000, plan.audioBps)
    }

    @Test
    fun `long clips drop resolution instead of turning to mush`() {
        val short = SizePlanner.plan(clip(30), target)
        val long = SizePlanner.plan(clip(300), target)
        assertTrue(long.height < short.height)
        val bitsPerPixel = long.videoBps / (long.width.toDouble() * long.height * 30)
        assertTrue(bitsPerPixel >= SizePlanner.MIN_BITS_PER_PIXEL)
    }

    @Test
    fun `portrait video stays portrait with the same aspect ratio`() {
        val plan = SizePlanner.plan(clip(240, w = 1080, h = 1920), target)
        assertTrue(plan.height > plan.width)
        assertEquals(1080.0 / 1920, plan.width.toDouble() / plan.height, 0.01)
    }

    @Test
    fun `output is never upscaled and dimensions are always even`() {
        val small = SizePlanner.plan(clip(5, w = 479, h = 853), target)
        assertTrue(small.width <= 479 && small.height <= 853)
        for (seconds in listOf(5, 90, 900)) {
            val plan = SizePlanner.plan(clip(seconds, w = 1437, h = 811), target)
            assertEquals(0, plan.width % 2)
            assertEquals(0, plan.height % 2)
        }
    }

    @Test
    fun `4k is brought down to 1080p at most`() {
        val plan = SizePlanner.plan(clip(8, w = 3840, h = 2160), target)
        assertEquals(1920, plan.width)
        assertEquals(1080, plan.height)
    }

    @Test
    fun `60 fps is kept when affordable and halved when not`() {
        assertEquals(0, SizePlanner.plan(clip(10, fps = 60f), target).fps)
        assertEquals(30, SizePlanner.plan(clip(120, fps = 60f), target).fps)
        assertEquals(0, SizePlanner.plan(clip(120, fps = 30f), target).fps)
        assertEquals(0, SizePlanner.plan(clip(120, fps = 0f), target).fps)
    }

    @Test
    fun `silent video spends nothing on audio`() {
        val plan = SizePlanner.plan(clip(60).copy(hasAudio = false), target)
        assertEquals(0, plan.audioBps)
    }

    @Test
    fun `very long video bottoms out at the floor instead of going negative`() {
        val plan = SizePlanner.plan(clip(3 * 3600), target)
        assertEquals(SizePlanner.MIN_VIDEO_BPS, plan.videoBps)
        assertEquals(64_000, plan.audioBps)
    }

    @Test
    fun `an overshoot is corrected in proportion`() {
        val source = clip(60)
        val first = SizePlanner.plan(source, target)
        val tighter = SizePlanner.tighten(source, first, actualBytes = 23 * mb, targetBytes = target)
        assertNotNull(tighter)
        val ratio = tighter!!.videoBps.toDouble() / first.videoBps
        assertEquals(20.0 * SizePlanner.FILL / 23, ratio, 0.03)
    }

    @Test
    fun `a retry always steps down, even after a tiny overshoot`() {
        val source = clip(60)
        val first = SizePlanner.plan(source, target)
        val tighter = SizePlanner.tighten(source, first, actualBytes = target + 1, targetBytes = target)!!
        assertTrue(tighter.videoBps <= first.videoBps * 0.95)
    }

    @Test
    fun `nothing left to squeeze at the floor`() {
        val source = clip(3 * 3600)
        val first = SizePlanner.plan(source, target)
        assertNull(SizePlanner.tighten(source, first, actualBytes = 300 * mb, targetBytes = target))
    }
}

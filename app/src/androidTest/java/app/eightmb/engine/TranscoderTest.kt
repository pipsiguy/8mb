package app.eightmb.engine

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer

/**
 * Runs the real encoder on a device: a 2 second 640x360 60 fps clip with
 * 192 kbps audio goes in, and must come out smaller in every dimension.
 */
@RunWith(AndroidJUnit4::class)
class TranscoderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val src = File(context.cacheDir, "transcoder_test_src.mp4")
    private val out = File(context.cacheDir, "transcoder_test_out.mp4")

    @Before
    fun copyClip() {
        instrumentation.context.assets.open("clip_360p60.mp4").use { input ->
            src.outputStream().use { input.copyTo(it) }
        }
        out.delete()
    }

    @After
    fun cleanUp() {
        src.delete()
        out.delete()
    }

    @Test
    fun downscalesHalvesFrameRateAndReencodesAudio() {
        val plan = Plan(videoBps = 300_000, audioBps = 64_000, width = 320, height = 180, fps = 30, estimatedBytes = 0)
        var lastPercent = -1

        val bytes = runBlocking {
            Transcoder.run(context, Uri.fromFile(src), plan, out) { lastPercent = it }
        }

        assertTrue("output exists", out.exists())
        assertEquals(out.length(), bytes)
        assertTrue("progress was reported", lastPercent in 1..100)

        val result = VideoProbe.probe(context, Uri.fromFile(out))
        assertEquals(320, result.width)
        assertEquals(180, result.height)
        assertTrue("duration ${result.durationMs}", result.durationMs in 1700..2300)
        assertTrue("fps ${result.fps}", result.fps in 25f..35f)
        assertTrue(result.hasAudio)

        val tracks = tracks(out)
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, tracks.getValue("video").mime)
        assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, tracks.getValue("audio").mime)
        // 192 kbps in. If the audio had been copied instead of re-encoded it
        // would still be around 48 KB for these two seconds.
        assertTrue("audio bytes ${tracks.getValue("audio").bytes}", tracks.getValue("audio").bytes < 30_000)
    }

    @Test
    fun cancellingDeletesThePartialFile() {
        val plan = Plan(videoBps = 300_000, audioBps = 64_000, width = 320, height = 180, fps = 0, estimatedBytes = 0)
        runBlocking {
            val job = launch { Transcoder.run(context, Uri.fromFile(src), plan, out) {} }
            delay(300)
            job.cancelAndJoin()
            // The cleanup is posted to the main thread; give it a moment.
            delay(500)
        }
        instrumentation.waitForIdleSync()
        assertFalse("partial output is gone", out.exists())
    }

    private class Track(val mime: String, val bytes: Long)

    private fun tracks(file: File): Map<String, Track> {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)
        val sizes = LongArray(extractor.trackCount)
        val buffer = ByteBuffer.allocate(1 shl 20)
        for (i in 0 until extractor.trackCount) extractor.selectTrack(i)
        while (true) {
            val n = extractor.readSampleData(buffer, 0)
            if (n < 0) break
            sizes[extractor.sampleTrackIndex] += n.toLong()
            extractor.advance()
        }
        val result = (0 until extractor.trackCount).associate { i ->
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)!!
            mime.substringBefore('/') to Track(mime, sizes[i])
        }
        extractor.release()
        return result
    }
}

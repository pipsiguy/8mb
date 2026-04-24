package app.eightmb.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BitrateCalculatorTest {

    private val target = 8L * 1000 * 1000

    @Test
    fun short1080p_downscales_sensibly() {
        val plan = BitrateCalculator.plan(
            targetBytes = target,
            durationMs = 30_000,
            srcWidth = 1920,
            srcHeight = 1080,
            srcBitrateBps = 8_000_000,
            srcBytes = 30_000_000,
        )
        assertTrue(plan is CompressionPlan.Transcode)
        val t = plan as CompressionPlan.Transcode
        assertTrue("bitrate ${t.videoBitrate}", t.videoBitrate in 1_800_000..2_100_000)
        assertTrue("width ${t.outWidth}", t.outWidth in 854..1920)
        assertTrue("height ${t.outHeight}", t.outHeight in 480..1080)
    }

    @Test
    fun long_video_drops_resolution() {
        val plan = BitrateCalculator.plan(
            targetBytes = target,
            durationMs = 120_000,
            srcWidth = 1920,
            srcHeight = 1080,
            srcBitrateBps = 8_000_000,
            srcBytes = 100_000_000,
        )
        assertTrue(plan is CompressionPlan.Transcode)
        val t = plan as CompressionPlan.Transcode
        assertTrue("bitrate too high: ${t.videoBitrate}", t.videoBitrate <= 600_000)
        assertTrue("dims too big: ${t.outWidth}x${t.outHeight}", maxOf(t.outWidth, t.outHeight) <= 854)
    }

    @Test
    fun already_under_target_is_passthrough() {
        val plan = BitrateCalculator.plan(
            targetBytes = target,
            durationMs = 10_000,
            srcWidth = 720,
            srcHeight = 1280,
            srcBitrateBps = 2_000_000,
            srcBytes = 2_500_000,
        )
        assertEquals(CompressionPlan.Passthrough, plan)
    }

    @Test
    fun floor_honored_on_pathological_long_input() {
        val plan = BitrateCalculator.plan(
            targetBytes = target,
            durationMs = 30 * 60_000,
            srcWidth = 1920,
            srcHeight = 1080,
            srcBitrateBps = 10_000_000,
            srcBytes = 1_000_000_000,
        )
        val t = plan as CompressionPlan.Transcode
        assertEquals(BitrateCalculator.MIN_VIDEO_BPS, t.videoBitrate)
    }

    @Test
    fun vertical_video_keeps_orientation() {
        val plan = BitrateCalculator.plan(
            targetBytes = target,
            durationMs = 30_000,
            srcWidth = 1080,
            srcHeight = 1920,
            srcBitrateBps = 8_000_000,
            srcBytes = 30_000_000,
        )
        val t = plan as CompressionPlan.Transcode
        assertTrue("should be portrait: ${t.outWidth}x${t.outHeight}", t.outHeight >= t.outWidth)
    }

    @Test
    fun dims_are_even() {
        val plan = BitrateCalculator.plan(
            targetBytes = target,
            durationMs = 45_000,
            srcWidth = 1081,
            srcHeight = 1921,
            srcBitrateBps = 5_000_000,
            srcBytes = 28_000_000,
        )
        val t = plan as CompressionPlan.Transcode
        assertEquals(0, t.outWidth % 2)
        assertEquals(0, t.outHeight % 2)
    }
}

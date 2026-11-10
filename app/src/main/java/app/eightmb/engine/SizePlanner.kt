package app.eightmb.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What we know about the video being compressed. */
data class Source(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    /** Frames per second, or 0 when unknown. */
    val fps: Float = 0f,
    val hasAudio: Boolean = true,
    /** 0 when unknown. */
    val sizeBytes: Long = 0,
)

/** Encoder settings for one pass. */
data class Plan(
    val videoBps: Int,
    /** 0 when the source has no audio. */
    val audioBps: Int,
    val width: Int,
    val height: Int,
    /** Frame rate to drop to, or 0 to keep the source's. */
    val fps: Int,
    val estimatedBytes: Long,
)

/**
 * Turns "fit this video in N bytes" into encoder settings.
 *
 * The size of a video is just bitrate x duration, so the bitrate falls out of
 * the budget. Resolution and frame rate are then lowered until that bitrate is
 * enough to look decent rather than a blocky mess at full size.
 */
object SizePlanner {
    /** Aim a little under the target: hardware encoders overshoot. */
    const val FILL = 0.93

    const val MIN_VIDEO_BPS = 120_000

    /** Below this many bits per pixel per frame H.264 falls apart. */
    const val MIN_BITS_PER_PIXEL = 0.08

    private const val KEPT_FPS_CEILING = 30
    private const val MAX_LONG_SIDE = 1920
    private val SHORT_SIDES = intArrayOf(1080, 720, 540, 480, 360, 240)

    fun fits(source: Source, targetBytes: Long): Boolean = source.sizeBytes in 1..targetBytes

    fun plan(source: Source, targetBytes: Long): Plan {
        val seconds = seconds(source)
        val totalBps = (targetBytes * 8.0 * FILL / seconds).toLong()
        val audioBps = audioBitrate(source, totalBps)
        val videoBps = (totalBps - audioBps).coerceIn(MIN_VIDEO_BPS.toLong(), Int.MAX_VALUE.toLong())
        return shape(source, videoBps.toInt(), audioBps)
    }

    /**
     * After a pass that came out too big, scale the video bitrate by how far
     * off it was. Returns null when there is nothing left to squeeze.
     */
    fun tighten(source: Source, previous: Plan, actualBytes: Long, targetBytes: Long): Plan? {
        if (previous.videoBps <= MIN_VIDEO_BPS) return null
        val audioBytes = previous.audioBps * seconds(source) / 8.0
        val videoWas = max(actualBytes - audioBytes, 1.0)
        val videoAllowed = targetBytes * FILL - audioBytes
        val scaled = (previous.videoBps * (videoAllowed / videoWas)).toInt()
        // Always make a real step down, so a retry can't repeat the same result.
        val videoBps = min(scaled, (previous.videoBps * 0.95).toInt()).coerceAtLeast(MIN_VIDEO_BPS)
        return shape(source, videoBps, previous.audioBps)
    }

    private fun shape(source: Source, videoBps: Int, audioBps: Int): Plan {
        val sourceFps = if (source.fps > 1f) source.fps else 30f
        val baseFps = min(sourceFps, KEPT_FPS_CEILING.toFloat())

        var size = scaled(source, SHORT_SIDES.last())
        for (shortSide in SHORT_SIDES) {
            val candidate = scaled(source, shortSide)
            if (bitsPerPixel(videoBps, candidate, baseFps) >= MIN_BITS_PER_PIXEL) {
                size = candidate
                break
            }
        }

        // Keep 60 fps only when the budget can afford twice the frames.
        val keepFps = sourceFps <= KEPT_FPS_CEILING + 3 ||
            bitsPerPixel(videoBps, size, sourceFps) >= MIN_BITS_PER_PIXEL

        val seconds = seconds(source)
        return Plan(
            videoBps = videoBps,
            audioBps = audioBps,
            width = size.first,
            height = size.second,
            fps = if (keepFps) 0 else KEPT_FPS_CEILING,
            estimatedBytes = ((videoBps.toLong() + audioBps) * seconds / 8.0).toLong(),
        )
    }

    private fun seconds(source: Source): Double = max(source.durationMs / 1000.0, 0.5)

    private fun audioBitrate(source: Source, totalBps: Long): Int = when {
        !source.hasAudio -> 0
        totalBps >= 1_200_000 -> 128_000
        totalBps >= 500_000 -> 96_000
        else -> 64_000
    }

    private fun bitsPerPixel(videoBps: Int, size: Pair<Int, Int>, fps: Float): Double =
        videoBps / (size.first.toDouble() * size.second * fps)

    /** Source size shrunk (never grown) so its short side is at most [shortSide]. */
    private fun scaled(source: Source, shortSide: Int): Pair<Int, Int> {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return if (shortSide >= 720) 1280 to 720 else even(shortSide * 16 / 9) to shortSide
        val ratio = minOf(
            1.0,
            shortSide.toDouble() / min(w, h),
            MAX_LONG_SIDE.toDouble() / max(w, h),
        )
        return even((w * ratio).roundToInt()) to even((h * ratio).roundToInt())
    }

    private fun even(n: Int): Int = max(2, n - n % 2)
}

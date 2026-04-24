package app.eightmb.engine

import kotlin.math.max
import kotlin.math.roundToInt

sealed interface CompressionPlan {
    data object Passthrough : CompressionPlan
    data class Transcode(
        val videoBitrate: Int,
        val audioBitrate: Int,
        val outWidth: Int,
        val outHeight: Int,
        val plannedBytes: Long,
    ) : CompressionPlan
}

object BitrateCalculator {
    const val SAFETY_FACTOR = 0.92
    const val AUDIO_BITRATE_BPS = 96_000
    const val MUX_OVERHEAD_BPS = 8_000
    const val MIN_VIDEO_BPS = 150_000
    const val MIN_BITS_PER_PIXEL = 0.08
    const val ASSUMED_FPS = 30

    private val RESOLUTION_LADDER = listOf(
        1920 to 1080,
        1280 to 720,
        960 to 540,
        854 to 480,
        640 to 360,
        426 to 240,
    )

    fun plan(
        targetBytes: Long,
        durationMs: Long,
        srcWidth: Int,
        srcHeight: Int,
        srcBitrateBps: Int = 0,
        srcBytes: Long = 0,
    ): CompressionPlan {
        val durationSec = max(durationMs / 1000.0, 0.1)

        if (srcBytes in 1..targetBytes) return CompressionPlan.Passthrough

        val budgetBits = targetBytes * 8.0 * SAFETY_FACTOR
        val totalBps = (budgetBits / durationSec).toInt()
        val rawVideoBps = totalBps - AUDIO_BITRATE_BPS - MUX_OVERHEAD_BPS
        val videoBps = max(rawVideoBps, MIN_VIDEO_BPS)

        if (srcBitrateBps in 1 until (videoBps * 1.05).toInt() &&
            srcBytes in 1..(targetBytes * 1.02).toLong()
        ) {
            return CompressionPlan.Passthrough
        }

        val (w, h) = pickResolution(srcWidth, srcHeight, videoBps)

        return CompressionPlan.Transcode(
            videoBitrate = videoBps,
            audioBitrate = AUDIO_BITRATE_BPS,
            outWidth = w,
            outHeight = h,
            plannedBytes = (totalBps.toLong() * durationSec / 8).toLong(),
        )
    }

    private fun pickResolution(srcW: Int, srcH: Int, videoBps: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return 1280 to 720
        val landscape = srcW >= srcH
        for ((longEdge, shortEdge) in RESOLUTION_LADDER) {
            val (tw, th) = if (landscape) longEdge to shortEdge else shortEdge to longEdge
            val scaled = scaleToFit(srcW, srcH, tw, th)
            val bpp = videoBps.toDouble() / (scaled.first.toDouble() * scaled.second * ASSUMED_FPS)
            if (bpp >= MIN_BITS_PER_PIXEL) {
                return scaled
            }
        }
        val smallest = RESOLUTION_LADDER.last()
        val (tw, th) = if (landscape) smallest.first to smallest.second else smallest.second to smallest.first
        return scaleToFit(srcW, srcH, tw, th)
    }

    private fun scaleToFit(srcW: Int, srcH: Int, maxW: Int, maxH: Int): Pair<Int, Int> {
        if (srcW <= maxW && srcH <= maxH) return evenDim(srcW) to evenDim(srcH)
        val ratio = minOf(maxW.toDouble() / srcW, maxH.toDouble() / srcH)
        val w = evenDim((srcW * ratio).roundToInt())
        val h = evenDim((srcH * ratio).roundToInt())
        return w to h
    }

    private fun evenDim(n: Int): Int = if (n % 2 == 0) n else n - 1
}

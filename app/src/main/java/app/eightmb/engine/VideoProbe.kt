package app.eightmb.engine

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

data class VideoInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val bitrateBps: Int,
    val sizeBytes: Long,
    val mimeType: String?,
)

object VideoProbe {
    fun probe(context: Context, uri: Uri): VideoInfo {
        val retriever = MediaMetadataRetriever()
        val sizeBytes = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        }.getOrNull() ?: 0L
        return try {
            retriever.setDataSource(context, uri)
            val duration = retriever.ext(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.ext(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.ext(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.ext(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val bitrate = retriever.ext(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            val mime = retriever.ext(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            val (w, h) = if (rotation == 90 || rotation == 270) height to width else width to height
            VideoInfo(duration, w, h, bitrate, sizeBytes, mime)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun MediaMetadataRetriever.ext(key: Int): String? =
        runCatching { extractMetadata(key) }.getOrNull()
}

package app.eightmb.engine

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns

object VideoProbe {
    /** Reads the video's shape straight from its Uri. Nothing is copied. */
    fun probe(context: Context, uri: Uri): Source {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.long(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val width = retriever.long(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            val height = retriever.long(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            val rotation = retriever.long(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt()
            val frames = retriever.long(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
            val sideways = rotation == 90 || rotation == 270
            return Source(
                durationMs = duration,
                width = if (sideways) height else width,
                height = if (sideways) width else height,
                fps = if (frames > 0 && duration > 0) frames * 1000f / duration else 0f,
                hasAudio = hasAudio,
                sizeBytes = size(context, uri),
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun size(context: Context, uri: Uri): Long {
        val resolver = context.contentResolver
        runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { fd ->
                if (fd.length > 0) return fd.length
                val stat = fd.parcelFileDescriptor.statSize
                if (stat > 0) return stat
            }
        }
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
            }
        }
        return 0
    }

    private fun MediaMetadataRetriever.long(key: Int): Long =
        runCatching { extractMetadata(key)?.toLongOrNull() }.getOrNull() ?: 0L
}

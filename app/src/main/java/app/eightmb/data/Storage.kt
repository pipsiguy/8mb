package app.eightmb.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Everything the app writes to disk goes through here, and all of it is
 * temporary.
 *
 * v1 copied every source video into app storage, wrote the result next to it,
 * and deleted neither, so the app grew by (original + result) on every use.
 * Now the source is read in place and results live in the cache directory,
 * where only the last few recent ones are kept.
 */
object Storage {
    /** A result is kept this long so an app you shared it to can finish reading it. */
    const val KEEP_MS = 30 * 60 * 1000L

    /** ...but never more than this many, however recent. */
    const val KEEP_COUNT = 3

    data class Entry(val name: String, val modifiedAt: Long)

    /**
     * Pure retention rule: which of [entries] should be deleted at time [now],
     * keeping at most [keep] of the newest.
     */
    fun expired(entries: List<Entry>, now: Long, keep: Int = KEEP_COUNT): List<Entry> {
        val newestFirst = entries.sortedByDescending { it.modifiedAt }
        return newestFirst.filterIndexed { index, entry ->
            index >= keep || now - entry.modifiedAt > KEEP_MS
        }
    }

    private fun outDir(context: Context): File = File(context.cacheDir, "out").apply { mkdirs() }

    /**
     * Deletes old results, plus everything v1 left behind. Safe to call any
     * time. Pass [makeRoom] just before writing a new result, so the new one
     * counts towards the limit instead of going over it.
     */
    @Synchronized
    fun sweep(context: Context, makeRoom: Boolean = false, now: Long = System.currentTimeMillis()) {
        context.getExternalFilesDir(null)?.let { external ->
            File(external, "shared").deleteRecursively()
            File(external, "compressed").deleteRecursively()
        }
        File(context.cacheDir, "image_cache").deleteRecursively()
        File(context.filesDir, "datastore").deleteRecursively()

        val files = outDir(context).listFiles().orEmpty()
        val keep = if (makeRoom) KEEP_COUNT - 1 else KEEP_COUNT
        val doomed = expired(files.map { Entry(it.name, it.lastModified()) }, now, keep).map { it.name }.toSet()
        files.filter { it.name in doomed }.forEach { it.delete() }
    }

    @Synchronized
    fun newOutput(context: Context, targetLabel: String, extension: String = "mp4"): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dir = outDir(context)
        var file = File(dir, "${targetLabel}_$stamp.$extension")
        var n = 2
        while (file.exists()) file = File(dir, "${targetLabel}_${stamp}_${n++}.$extension")
        return file
    }

    /** Copies a result into the phone's gallery (Movies/20MB). */
    fun saveToGallery(context: Context, file: File, mime: String): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, mime)
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/20MB")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: return null
        return try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }
}

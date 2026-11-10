package app.eightmb

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.eightmb.data.Storage
import app.eightmb.engine.Plan
import app.eightmb.engine.SizePlanner
import app.eightmb.engine.Source
import app.eightmb.engine.TranscodeException
import app.eightmb.engine.Transcoder
import app.eightmb.engine.VideoProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface Ui {
    data object Home : Ui

    data class Working(
        /** 0 while reading the file, then 1, 2, 3 for each encode attempt. */
        val pass: Int = 0,
        val percent: Int = 0,
        /** Seconds left, or -1 when not known yet. */
        val etaSec: Long = -1,
        val srcBytes: Long = 0,
        val estimatedBytes: Long = 0,
    ) : Ui

    data class Done(
        val file: File,
        val mime: String,
        val bytes: Long,
        val srcBytes: Long,
        val targetBytes: Long,
        /** The video already fit, so it was passed through as it was. */
        val untouched: Boolean = false,
        val saved: Saved = Saved.No,
    ) : Ui

    data class Failed(val message: String, val detail: String? = null) : Ui
}

enum class Saved { No, Saving, Yes, Failed }

class CompressViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Application.MODE_PRIVATE)

    private val _target = MutableStateFlow(
        prefs.getLong(KEY_TARGET, DEFAULT_TARGET).takeIf { it in TARGETS } ?: DEFAULT_TARGET
    )
    val target: StateFlow<Long> = _target.asStateFlow()

    private val _ui = MutableStateFlow<Ui>(Ui.Home)
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private var job: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { Storage.sweep(app) }
    }

    fun setTarget(bytes: Long) {
        _target.value = bytes
        prefs.edit().putLong(KEY_TARGET, bytes).apply()
    }

    fun start(src: Uri) {
        val previous = job
        val target = _target.value
        _ui.value = Ui.Working()
        job = viewModelScope.launch {
            previous?.cancelAndJoin()
            try {
                compress(src, target)
            } catch (c: CancellationException) {
                throw c
            } catch (t: TranscodeException) {
                _ui.value = Ui.Failed("This video couldn't be compressed.", t.code)
            } catch (t: Throwable) {
                _ui.value = Ui.Failed("That video couldn't be read.", t.message)
            } finally {
                CompressionService.progress.value = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _ui.value = Ui.Home
    }

    fun home() {
        if (_ui.value !is Ui.Working) _ui.value = Ui.Home
    }

    fun save() {
        val done = _ui.value as? Ui.Done ?: return
        if (done.saved == Saved.Saving || done.saved == Saved.Yes) return
        setSaved(done.file, Saved.Saving)
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                Storage.saveToGallery(getApplication(), done.file, done.mime)
            }
            setSaved(done.file, if (uri != null) Saved.Yes else Saved.Failed)
        }
    }

    private fun setSaved(file: File, saved: Saved) {
        _ui.update { if (it is Ui.Done && it.file == file) it.copy(saved = saved) else it }
    }

    private suspend fun compress(src: Uri, target: Long) {
        val app = getApplication<Application>()
        val source = withContext(Dispatchers.IO) {
            Storage.sweep(app, makeRoom = true)
            VideoProbe.probe(app, src)
        }
        require(source.durationMs > 0 && source.width > 0 && source.height > 0) { "No video track found" }
        val label = "${target / MB}MB"

        if (SizePlanner.fits(source, target)) {
            val mime = app.contentResolver.getType(src)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "mp4"
            val out = Storage.newOutput(app, label, extension)
            withContext(Dispatchers.IO) { copy(src, out) }
            _ui.value = Ui.Done(out, mime, out.length(), source.sizeBytes, target, untouched = true)
            return
        }

        val out = Storage.newOutput(app, label)
        var plan = SizePlanner.plan(source, target)
        var pass = 1
        try {
            keepAlive()
            while (true) {
                val bytes = encode(src, source, plan, out, pass)
                val next = if (bytes > target && pass < MAX_PASSES) {
                    SizePlanner.tighten(source, plan, bytes, target)
                } else null
                if (next == null) {
                    _ui.value = Ui.Done(out, "video/mp4", bytes, source.sizeBytes, target)
                    return
                }
                out.delete()
                plan = next
                pass++
            }
        } catch (t: Throwable) {
            out.delete()
            throw t
        }
    }

    private suspend fun encode(src: Uri, source: Source, plan: Plan, out: File, pass: Int): Long {
        val started = SystemClock.elapsedRealtime()
        val base = Ui.Working(pass, 0, -1, source.sizeBytes, plan.estimatedBytes)
        _ui.value = base
        CompressionService.progress.value = 0
        return Transcoder.run(getApplication(), src, plan, out) { percent ->
            val elapsed = SystemClock.elapsedRealtime() - started
            val eta = if (percent >= 3) elapsed * (100 - percent) / percent / 1000 else -1
            _ui.update { if (it is Ui.Working) base.copy(percent = percent, etaSec = eta) else it }
            CompressionService.progress.value = percent
        }
    }

    private fun copy(src: Uri, out: File) {
        try {
            val input = getApplication<Application>().contentResolver.openInputStream(src)
            requireNotNull(input) { "Couldn't open the video" }
            input.use { stream -> out.outputStream().use { stream.copyTo(it) } }
        } catch (t: Throwable) {
            out.delete()
            throw t
        }
    }

    /** Asks Android not to freeze us if the user leaves mid-compression. */
    private fun keepAlive() {
        val app = getApplication<Application>()
        CompressionService.progress.value = 0
        // Not allowed if we're somehow already in the background. Compression
        // still runs; it just pauses while the app is hidden.
        runCatching { app.startForegroundService(Intent(app, CompressionService::class.java)) }
    }

    companion object {
        const val MB = 1_000_000L
        val TARGETS = listOf(10 * MB, 20 * MB, 50 * MB)
        const val DEFAULT_TARGET = 20 * MB
        private const val KEY_TARGET = "target_bytes"
        private const val MAX_PASSES = 3
    }
}

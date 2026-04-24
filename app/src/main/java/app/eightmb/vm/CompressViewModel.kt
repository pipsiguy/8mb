package app.eightmb.vm

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.eightmb.data.MediaStoreSaver
import app.eightmb.data.RecentCompressionsStore
import app.eightmb.data.RecentItem
import app.eightmb.data.TargetSizeStore
import app.eightmb.engine.BitrateCalculator
import app.eightmb.engine.CompressionEngine
import app.eightmb.engine.CompressionPlan
import app.eightmb.engine.VideoProbe
import app.eightmb.service.CompressionService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

sealed interface UiState {
    data object Idle : UiState
    data class Preparing(val srcUri: Uri) : UiState
    data class Compressing(
        val percent: Float,
        val etaSec: Long,
        val srcBytes: Long,
        val plannedBytes: Long,
    ) : UiState
    data class Done(
        val outFile: File,
        val outBytes: Long,
        val srcBytes: Long,
        val targetBytes: Long,
    ) : UiState
    data class Error(val message: String) : UiState
}

class CompressViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = CompressionEngine(app)
    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state.asStateFlow()

    val targetBytes: StateFlow<Long> = TargetSizeStore.flow(app)
        .stateIn(viewModelScope, SharingStarted.Eagerly, TargetSizeStore.DEFAULT_BYTES)

    val recents = RecentCompressionsStore.flow(app)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var job: Job? = null

    fun setTargetBytes(bytes: Long) {
        viewModelScope.launch { TargetSizeStore.set(getApplication(), bytes) }
    }

    fun start(srcUri: Uri) {
        job?.cancel()
        _state.value = UiState.Preparing(srcUri)
        job = viewModelScope.launch(handler) {
            val ctx = getApplication<Application>()
            val local = withContext(Dispatchers.IO) {
                try { cacheInput(ctx, srcUri) } catch (t: Throwable) { null }
            }
            if (local == null) {
                _state.value = UiState.Error("Could not read the video")
                return@launch
            }
            val info = withContext(Dispatchers.IO) { VideoProbe.probe(ctx, Uri.fromFile(local)) }
            val target = targetBytes.value
            val plan = BitrateCalculator.plan(
                targetBytes = target,
                durationMs = info.durationMs,
                srcWidth = info.width,
                srcHeight = info.height,
                srcBitrateBps = info.bitrateBps,
                srcBytes = info.sizeBytes,
            )
            when (plan) {
                is CompressionPlan.Passthrough -> {
                    _state.value = UiState.Done(local, info.sizeBytes, info.sizeBytes, target)
                    persistRecent(local, info.sizeBytes, info.sizeBytes)
                }
                is CompressionPlan.Transcode -> runTranscode(Uri.fromFile(local), plan, info.sizeBytes, target)
            }
        }
    }

    private suspend fun runTranscode(
        src: Uri, plan: CompressionPlan.Transcode, srcBytes: Long, target: Long,
    ) {
        _state.value = UiState.Compressing(0f, -1L, srcBytes, plan.plannedBytes)
        startService()
        try {
            engine.compress(src, plan).collect { ev ->
                when (ev) {
                    is CompressionEngine.Event.Progress -> {
                        _state.value = UiState.Compressing(
                            percent = ev.percent.coerceAtLeast(0f),
                            etaSec = ev.etaSec,
                            srcBytes = srcBytes,
                            plannedBytes = plan.plannedBytes,
                        )
                        updateService(ev.percent)
                    }
                    is CompressionEngine.Event.Success -> {
                        _state.value = UiState.Done(ev.outFile, ev.outBytes, srcBytes, target)
                        persistRecent(ev.outFile, ev.outBytes, srcBytes)
                    }
                    is CompressionEngine.Event.Failure -> {
                        _state.value = UiState.Error(ev.message)
                    }
                    CompressionEngine.Event.Cancelled -> {
                        _state.value = UiState.Idle
                    }
                }
            }
        } finally {
            stopService()
        }
    }

    private suspend fun persistRecent(out: File, outBytes: Long, srcBytes: Long) {
        RecentCompressionsStore.add(
            getApplication(),
            RecentItem(out.absolutePath, outBytes, srcBytes, System.currentTimeMillis()),
        )
    }

    fun cancel() {
        job?.cancel()
        _state.value = UiState.Idle
        stopService()
    }

    fun backToIdle() {
        _state.value = UiState.Idle
    }

    fun share(file: File) {
        val ctx = getApplication<Application>()
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun saveToGallery(file: File, onResult: (Boolean) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching { MediaStoreSaver.saveToMovies(getApplication(), file) != null }
                .getOrDefault(false)
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    fun recompressTighter(currentOut: File, srcBytes: Long, outBytes: Long) {
        val target = targetBytes.value
        val shrink = (target.toDouble() / outBytes.coerceAtLeast(1)).coerceAtMost(1.0)
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                VideoProbe.probe(getApplication(), Uri.fromFile(currentOut))
            }
            val bitrate = ((info.bitrateBps.takeIf { it > 0 } ?: 1_000_000) * shrink * 0.95).toInt()
            val plan = BitrateCalculator.plan(
                targetBytes = target,
                durationMs = info.durationMs,
                srcWidth = info.width,
                srcHeight = info.height,
                srcBitrateBps = bitrate,
                srcBytes = 0,
            )
            if (plan is CompressionPlan.Transcode) {
                runTranscode(Uri.fromFile(currentOut), plan, srcBytes, target)
            }
        }
    }

    private fun startService() {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, CompressionService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    private fun updateService(percent: Float) {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, CompressionService::class.java).apply {
            putExtra("percent", percent)
        }
        ctx.startService(intent)
    }

    private fun stopService() {
        val ctx = getApplication<Application>()
        ctx.stopService(Intent(ctx, CompressionService::class.java))
    }

    private fun cacheInput(ctx: Context, src: Uri): File {
        val dir = File(ctx.getExternalFilesDir(null), "shared").apply { mkdirs() }
        val out = File(dir, "in_${UUID.randomUUID()}.mp4")
        ctx.contentResolver.openInputStream(src).use { input ->
            requireNotNull(input) { "Could not open source stream" }
            FileOutputStream(out).use { input.copyTo(it) }
        }
        return out
    }

    private val handler = CoroutineExceptionHandler { _, t ->
        Log.e("CompressVM", "error", t)
        _state.value = UiState.Error(t.message ?: t.javaClass.simpleName)
        stopService()
    }
}

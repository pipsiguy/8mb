package app.eightmb.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.io.File
import java.util.UUID
import kotlin.math.max

@OptIn(UnstableApi::class)
class CompressionEngine(private val context: Context) {

    sealed interface Event {
        data class Progress(val percent: Float, val etaSec: Long) : Event
        data class Success(val outFile: File, val outBytes: Long) : Event
        data class Failure(val message: String) : Event
        data object Cancelled : Event
    }

    fun compress(src: Uri, plan: CompressionPlan.Transcode): Flow<Event> = callbackFlow {
        val outDir = File(context.getExternalFilesDir(null), "compressed").apply { mkdirs() }
        val outFile = File(outDir, "8mb_${UUID.randomUUID()}.mp4")
        val startNs = System.nanoTime()

        val videoEncoderSettings = VideoEncoderSettings.Builder()
            .setBitrate(plan.videoBitrate)
            .setBitrateMode(android.media.MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
            .setRequestedVideoEncoderSettings(videoEncoderSettings)
            .setEnableFallback(true)
            .build()

        val videoEffects: ImmutableList<Effect> = ImmutableList.of(
            Presentation.createForWidthAndHeight(
                plan.outWidth,
                plan.outHeight,
                Presentation.LAYOUT_SCALE_TO_FIT,
            )
        )

        val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(src))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val mainHandler = Handler(Looper.getMainLooper())
        val progressHolder = ProgressHolder()
        var cancelled = false

        val transformer = Transformer.Builder(context.applicationContext)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoderFactory)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    val bytes = if (outFile.exists()) outFile.length() else exportResult.fileSizeBytes
                    trySend(Event.Success(outFile, bytes))
                    close()
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    trySend(Event.Failure(exportException.message ?: "Export failed"))
                    close()
                }
            })
            .build()

        val poller = object : Runnable {
            override fun run() {
                if (cancelled) return
                val state = try {
                    transformer.getProgress(progressHolder)
                } catch (t: Throwable) {
                    Transformer.PROGRESS_STATE_NOT_STARTED
                }
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val pct = progressHolder.progress.toFloat()
                    val elapsedSec = (System.nanoTime() - startNs) / 1e9
                    val eta = if (pct > 1f) max(0.0, (elapsedSec / pct) * (100f - pct)).toLong() else -1L
                    trySend(Event.Progress(pct, eta))
                } else if (state == Transformer.PROGRESS_STATE_UNAVAILABLE ||
                    state == Transformer.PROGRESS_STATE_WAITING_FOR_AVAILABILITY
                ) {
                    trySend(Event.Progress(-1f, -1L))
                }
                mainHandler.postDelayed(this, 250L)
            }
        }

        mainHandler.post {
            runCatching { transformer.start(editedItem, outFile.absolutePath) }
                .onFailure {
                    trySend(Event.Failure(it.message ?: "Failed to start export"))
                    close()
                }
            mainHandler.postDelayed(poller, 250L)
        }

        awaitClose {
            cancelled = true
            mainHandler.removeCallbacks(poller)
            mainHandler.post { runCatching { transformer.cancel() } }
        }
    }
}

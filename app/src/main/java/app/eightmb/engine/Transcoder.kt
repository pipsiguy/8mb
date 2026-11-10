package app.eightmb.engine

import android.content.Context
import android.media.MediaCodecInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TranscodeException(val code: String, cause: Throwable) : Exception(code, cause)

/** One hardware-accelerated encode of [src] into [out] (H.264 + AAC in MP4). */
@OptIn(UnstableApi::class)
object Transcoder {
    private const val POLL_MS = 200L

    /**
     * Reads [src] in place, writes [out], and returns the size of the result.
     * Cancelling the coroutine stops the encode and deletes the partial file.
     */
    suspend fun run(
        context: Context,
        src: Uri,
        plan: Plan,
        out: File,
        onProgress: (percent: Int) -> Unit,
    ): Long = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { cont ->
            val app = context.applicationContext
            val main = Handler(Looper.getMainLooper())
            var finished = false

            val encoders = DefaultEncoderFactory.Builder(app)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate(plan.videoBps)
                        .setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                        .build()
                )
                .setRequestedAudioEncoderSettings(
                    AudioEncoderSettings.Builder()
                        .setBitrate(plan.audioBps.coerceAtLeast(64_000))
                        .build()
                )
                .setEnableFallback(true)
                .build()

            val video = buildList<Effect> {
                if (plan.fps > 0) add(FrameDropEffect.createDefaultFrameDropEffect(plan.fps.toFloat()))
                add(Presentation.createForWidthAndHeight(plan.width, plan.height, Presentation.LAYOUT_SCALE_TO_FIT))
            }
            // An audio track that is already AAC would otherwise be copied over
            // untouched, at whatever bitrate it has, and blow the size budget.
            // Sonic at 1x changes nothing but makes Transformer re-encode it.
            val audio = listOf<AudioProcessor>(SonicAudioProcessor())

            val item = EditedMediaItem.Builder(MediaItem.fromUri(src))
                .setEffects(Effects(audio, video))
                .build()
            val composition = Composition.Builder(EditedMediaItemSequence(item))
                // H.264 can't carry HDR; without this HDR phone footage comes out washed out.
                .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                .build()

            val transformer = Transformer.Builder(app)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoders)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        finished = true
                        if (cont.isActive) cont.resume(out.length())
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        finished = true
                        out.delete()
                        if (cont.isActive) {
                            cont.resumeWithException(
                                TranscodeException(exportException.errorCodeName, exportException)
                            )
                        }
                    }
                })
                .build()

            val progress = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (finished) return
                    if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(progress.progress)
                    }
                    main.postDelayed(this, POLL_MS)
                }
            }

            cont.invokeOnCancellation {
                finished = true
                main.post {
                    main.removeCallbacks(poll)
                    runCatching { transformer.cancel() }
                    out.delete()
                }
            }

            try {
                transformer.start(composition, out.absolutePath)
                main.postDelayed(poll, POLL_MS)
            } catch (t: Throwable) {
                finished = true
                out.delete()
                cont.resumeWithException(t)
            }
        }
    }
}

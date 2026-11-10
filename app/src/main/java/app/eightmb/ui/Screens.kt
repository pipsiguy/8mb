package app.eightmb.ui

import android.media.MediaMetadataRetriever
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.eightmb.CompressViewModel
import app.eightmb.Saved
import app.eightmb.Ui
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private fun targetLabel(bytes: Long) = "${bytes / CompressViewModel.MB} MB"

@Composable
fun HomeScreen(target: Long, onTarget: (Long) -> Unit, onPick: () -> Unit) {
    val palette = LocalPalette.current
    Page(verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            Txt("20MB", Type.wordmark)
            Spacer(Modifier.height(44.dp))
            Txt("Make it fit.", Type.headline)
            Spacer(Modifier.height(8.dp))
            Txt("Pick a video and get it back under ${targetLabel(target)}.", Type.body, color = palette.muted)
            Spacer(Modifier.height(28.dp))
            PickArea(onPick)
            Spacer(Modifier.height(28.dp))
            Txt("Target size", Type.label, color = palette.muted)
            Spacer(Modifier.height(10.dp))
            Segmented(
                options = CompressViewModel.TARGETS,
                selected = target,
                label = ::targetLabel,
                onSelect = onTarget,
            )
        }
        Txt(
            "Your original is never changed, and nothing piles up on your phone.",
            Type.small,
            modifier = Modifier.padding(top = 32.dp),
            color = palette.muted,
        )
    }
}

@Composable
private fun PickArea(onPick: () -> Unit) {
    val palette = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(204.dp)
            .clip(shape)
            .background(if (pressed) palette.line else palette.card)
            .border(1.dp, palette.line, shape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onPick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(52.dp).clip(CircleShape).background(palette.accent),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(20.dp)) {
                val stroke = 2.25.dp.toPx()
                val mid = size.minDimension / 2
                drawLine(palette.onAccent, Offset(mid, 0f), Offset(mid, size.height), stroke, StrokeCap.Round)
                drawLine(palette.onAccent, Offset(0f, mid), Offset(size.width, mid), stroke, StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(16.dp))
        Txt("Choose a video", Type.title)
        Spacer(Modifier.height(2.dp))
        Txt("or share one to 20MB from any app", Type.small, color = palette.muted)
    }
}

@Composable
fun WorkingScreen(state: Ui.Working, onCancel: () -> Unit) {
    val palette = LocalPalette.current
    KeepScreenOn()
    Page(verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            Txt("20MB", Type.wordmark)
            Spacer(Modifier.height(44.dp))
            Txt(
                when (state.pass) {
                    0 -> "Reading video"
                    1 -> "Compressing"
                    else -> "Came out a little big. Squeezing again"
                },
                Type.title,
                color = palette.muted,
            )
            Spacer(Modifier.height(4.dp))
            Txt("${state.percent}%", Type.hero)
            Spacer(Modifier.height(20.dp))
            ProgressBar(state.percent / 100f)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Txt(
                    if (state.pass == 0) "" else
                        "${formatBytes(state.srcBytes)} to about ${formatBytes(state.estimatedBytes)}",
                    Type.small,
                    color = palette.muted,
                )
                if (state.etaSec >= 0) Txt("${formatEta(state.etaSec)} left", Type.small, color = palette.muted)
            }
        }
        Btn(
            "Cancel",
            onCancel,
            modifier = Modifier.padding(top = 32.dp).fillMaxWidth(),
            kind = ButtonKind.Outline,
        )
    }
}

@Composable
private fun ProgressBar(fraction: Float) {
    val palette = LocalPalette.current
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), label = "progress")
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(palette.card),
    ) {
        Box(
            Modifier
                .fillMaxWidth(shown)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(palette.accent),
        )
    }
}

@Composable
fun DoneScreen(state: Ui.Done, onShare: () -> Unit, onSave: () -> Unit, onNew: () -> Unit) {
    val palette = LocalPalette.current
    val target = targetLabel(state.targetBytes)
    val fits = state.bytes <= state.targetBytes
    Page(verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            Txt("20MB", Type.wordmark)
            Spacer(Modifier.height(28.dp))
            Thumbnail(state.file)
            Spacer(Modifier.height(24.dp))
            Txt(formatBytes(state.bytes), Type.hero)
            Spacer(Modifier.height(4.dp))
            Txt(
                when {
                    state.untouched -> "Already under $target, so it was left exactly as it is."
                    fits -> "${percentSmaller(state.bytes, state.srcBytes)}% smaller. It was ${formatBytes(state.srcBytes)}."
                    else -> "That's as small as it goes. This one is too long to fit in $target."
                },
                Type.body,
                color = palette.muted,
            )
        }
        Column(
            modifier = Modifier.padding(top = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Btn("Share", onShare, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn(
                    label = when (state.saved) {
                        Saved.No -> "Save"
                        Saved.Saving -> "Saving"
                        Saved.Yes -> "Saved"
                        Saved.Failed -> "Try save again"
                    },
                    onClick = onSave,
                    modifier = Modifier.weight(1f),
                    kind = ButtonKind.Outline,
                    enabled = state.saved == Saved.No || state.saved == Saved.Failed,
                )
                Btn("New video", onNew, Modifier.weight(1f), kind = ButtonKind.Outline)
            }
        }
    }
}

@Composable
private fun Thumbnail(file: File) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    val frame by produceState<ImageBitmap?>(initialValue = null, file) {
        value = withContext(Dispatchers.IO) { runCatching { firstFrame(file) }.getOrNull() }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(204.dp)
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.line, shape),
    ) {
        frame?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

private fun firstFrame(file: File): ImageBitmap? {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        return retriever
            .getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720)
            ?.asImageBitmap()
    } finally {
        runCatching { retriever.release() }
    }
}

@Composable
fun FailedScreen(state: Ui.Failed, onBack: () -> Unit) {
    val palette = LocalPalette.current
    Page(verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            Txt("20MB", Type.wordmark)
            Spacer(Modifier.height(44.dp))
            Txt("That didn't work.", Type.headline)
            Spacer(Modifier.height(8.dp))
            Txt(state.message, Type.body, color = palette.muted)
            if (!state.detail.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Txt(state.detail, Type.small, color = palette.muted, maxLines = 3)
            }
        }
        Btn(
            "Back",
            onBack,
            modifier = Modifier.padding(top = 32.dp).fillMaxWidth(),
            kind = ButtonKind.Outline,
        )
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

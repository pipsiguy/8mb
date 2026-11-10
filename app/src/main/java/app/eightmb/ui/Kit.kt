package app.eightmb.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The whole design system: warm paper, ink, one clay accent, a serif for the
 * things that matter. No shadows, no gradients, no Material library.
 */

@Immutable
class Palette(
    val paper: Color,
    val card: Color,
    val line: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val accentPressed: Color,
    val onAccent: Color,
)

private val LightPalette = Palette(
    paper = Color(0xFFFAF9F5),
    card = Color(0xFFF0EEE6),
    line = Color(0xFFDEDBCF),
    ink = Color(0xFF141413),
    muted = Color(0xFF6B6A63),
    accent = Color(0xFFC96442),
    accentPressed = Color(0xFFB5573A),
    onAccent = Color(0xFFFFFFFF),
)

private val DarkPalette = Palette(
    paper = Color(0xFF262624),
    card = Color(0xFF30302E),
    line = Color(0xFF45443F),
    ink = Color(0xFFFAF9F5),
    muted = Color(0xFFA8A69C),
    accent = Color(0xFFD97757),
    accentPressed = Color(0xFFC96442),
    onAccent = Color(0xFFFFFFFF),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides if (dark) DarkPalette else LightPalette, content = content)
}

object Type {
    private val serif = FontFamily.Serif

    val wordmark = TextStyle(fontFamily = serif, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    val headline = TextStyle(fontFamily = serif, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-0.6).sp)
    val hero = TextStyle(fontFamily = serif, fontSize = 68.sp, lineHeight = 74.sp, letterSpacing = (-1.5).sp)
    val title = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    val body = TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
    val small = TextStyle(fontSize = 13.sp, lineHeight = 19.sp)
    val label = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val button = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun Txt(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.ink,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color, textAlign = align),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Full-height page: paper background, system-bar insets, a readable column width. */
@Composable
fun Page(
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalPalette.current.paper)
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

enum class ButtonKind { Primary, Outline, Quiet }

@Composable
fun Btn(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    enabled: Boolean = true,
) {
    val palette = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(14.dp)
    val fill by animateColorAsState(
        when (kind) {
            ButtonKind.Primary -> if (pressed) palette.accentPressed else palette.accent
            else -> if (pressed) palette.card else palette.paper
        },
        label = "button",
    )
    val text = when (kind) {
        ButtonKind.Primary -> palette.onAccent
        ButtonKind.Outline -> palette.ink
        ButtonKind.Quiet -> palette.muted
    }
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(shape)
            .background(fill)
            .then(if (kind == ButtonKind.Outline) Modifier.border(1.dp, palette.line, shape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(label, Type.button, color = if (enabled) text else palette.muted, maxLines = 1)
    }
}

/** A flat segmented picker: the chosen option sits on paper, the rest on card. */
@Composable
fun <T> Segmented(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.card)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            val chosen = option == selected
            val shape = RoundedCornerShape(10.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(shape)
                    .then(
                        if (chosen) Modifier.background(palette.paper).border(1.dp, palette.line, shape)
                        else Modifier
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.RadioButton,
                        onClick = { onSelect(option) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Txt(label(option), Type.button, color = if (chosen) palette.ink else palette.muted, maxLines = 1)
            }
        }
    }
}

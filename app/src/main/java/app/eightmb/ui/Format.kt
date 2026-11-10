package app.eightmb.ui

import java.util.Locale
import kotlin.math.roundToInt

/** "19.4 MB", "640 KB". Decimal megabytes, the way upload limits are counted. */
fun formatBytes(bytes: Long): String = when {
    bytes >= 99_950_000 -> String.format(Locale.US, "%.0f MB", bytes / 1e6)
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1e6)
    bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1e3)
    else -> "$bytes B"
}

/** "0:42". */
fun formatEta(seconds: Long): String = String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)

/** How much smaller [bytes] is than [original], as a whole percent. */
fun percentSmaller(bytes: Long, original: Long): Int =
    if (original <= 0) 0 else ((1 - bytes.toDouble() / original) * 100).roundToInt().coerceIn(0, 99)

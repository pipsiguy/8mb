package app.eightmb.ui

import java.util.Locale
import kotlin.math.max

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val mb = bytes / 1_000_000.0
    if (mb >= 1) return String.format(Locale.US, "%.1f MB", mb)
    val kb = bytes / 1000.0
    if (kb >= 1) return String.format(Locale.US, "%.0f KB", kb)
    return "$bytes B"
}

fun formatEta(sec: Long): String {
    if (sec < 0) return "--:--"
    val s = max(0L, sec)
    val mm = s / 60
    val ss = s % 60
    return String.format(Locale.US, "%d:%02d", mm, ss)
}

package com.example.looma.core.ui.format

import androidx.compose.runtime.Composable
import java.util.Locale
import kotlin.math.abs

@Composable
actual fun formatShortFileSize(bytes: Long): String = formatDesktopBytes(bytes, short = true)

@Composable
actual fun formatFileSize(bytes: Long): String = formatDesktopBytes(bytes, short = false)

internal fun formatDesktopBytes(bytes: Long, short: Boolean): String {
    val negative = bytes < 0
    val absBytes = if (bytes == Long.MIN_VALUE) Long.MAX_VALUE else abs(bytes)
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
    var value = absBytes.toDouble()
    var unitIndex = 0
    while (value >= 1000.0 && unitIndex < units.lastIndex) {
        value /= 1000.0
        unitIndex++
    }
    val prefix = if (negative) "-" else ""
    if (unitIndex == 0) {
        return "$prefix$absBytes ${units[0]}"
    }
    val format = when {
        value < 10.0 -> if (short) "%.1f" else "%.2f"
        value < 100.0 -> if (short) "%.1f" else "%.2f"
        else -> "%.0f"
    }
    val formatted = String.format(Locale.getDefault(), format, value)
    return "$prefix$formatted ${units[unitIndex]}"
}

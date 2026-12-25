package com.example.looma.core.note

import java.util.Locale

const val MAX_SAFE_WINDOWS_PATH_LENGTH = 240

private val WINDOWS_RESERVED_DEVICE_NAMES: Set<String> = setOf(
    "CON",
    "PRN",
    "AUX",
    "NUL",
    "COM1",
    "COM2",
    "COM3",
    "COM4",
    "COM5",
    "COM6",
    "COM7",
    "COM8",
    "COM9",
    "LPT1",
    "LPT2",
    "LPT3",
    "LPT4",
    "LPT5",
    "LPT6",
    "LPT7",
    "LPT8",
    "LPT9",
)

fun isWindowsReservedDeviceName(segment: String): Boolean {
    if (segment.isEmpty()) return false
    val base = segment.substringBefore('.').trimEnd(' ').uppercase(Locale.ROOT)
    return base in WINDOWS_RESERVED_DEVICE_NAMES
}

fun hasTrailingSpaceOrDot(segment: String): Boolean =
    segment.endsWith(' ') || segment.endsWith('.')

expect fun isLongPathSupported(): Boolean

fun defaultMaxPathLength(): Int? =
    if (isLongPathSupported()) null else MAX_SAFE_WINDOWS_PATH_LENGTH

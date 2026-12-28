package com.example.looma

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

class LaunchGate(released: Boolean = false) {
    private val deadline = TimeSource.Monotonic.markNow() + 1_000.milliseconds

    var isReleased by mutableStateOf(released)
        private set

    val remainingMillis: Long
        get() = (-deadline.elapsedNow()).inWholeMilliseconds.coerceAtLeast(0L)

    fun release() {
        isReleased = true
    }
}

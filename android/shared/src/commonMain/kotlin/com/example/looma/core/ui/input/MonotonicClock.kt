package com.example.looma.core.ui.input

import kotlin.time.TimeSource

object MonotonicClock {
    private val origin = TimeSource.Monotonic.markNow()

    fun uptimeMillis(): Long = origin.elapsedNow().inWholeMilliseconds
}

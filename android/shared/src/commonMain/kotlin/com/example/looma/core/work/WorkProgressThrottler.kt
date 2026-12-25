package com.example.looma.core.work

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class WorkProgressThrottler<P>(
    private val minInterval: Duration = DEFAULT_INTERVAL,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private var lastMark: TimeMark? = null
    private var lastPhase: P? = null

    fun shouldEmit(phase: P, completed: Int, total: Int): Boolean {
        val previous = lastMark
        val phaseChanged = previous == null || phase != lastPhase
        val finished = total > 0 && completed >= total
        if (!phaseChanged && !finished && previous.elapsedNow() < minInterval) {
            return false
        }
        lastMark = timeSource.markNow()
        lastPhase = phase
        return true
    }

    fun reset() {
        lastMark = null
        lastPhase = null
    }

    companion object {
        val DEFAULT_INTERVAL: Duration = 400.milliseconds
    }
}

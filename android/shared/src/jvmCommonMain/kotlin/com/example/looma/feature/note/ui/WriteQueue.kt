package com.example.looma.feature.note.ui

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WriteQueue {
    private val mutex = Mutex()
    private val _epoch = AtomicLong(0L)
    private val _activeJobs = AtomicInteger(0)

    val epoch: Long get() = _epoch.get()
    val activeJobs: Int get() = _activeJobs.get()

    fun advanceEpoch(): Long = _epoch.incrementAndGet()

    suspend fun <T> enqueue(block: suspend () -> T): T? {
        val enqueuedEpoch = epoch
        _activeJobs.incrementAndGet()
        return try {
            if (enqueuedEpoch != epoch) return null
            mutex.withLock {
                if (enqueuedEpoch != epoch) null else block()
            }
        } finally {
            _activeJobs.decrementAndGet()
        }
    }
}

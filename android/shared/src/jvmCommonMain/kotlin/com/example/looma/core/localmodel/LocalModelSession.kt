package com.example.looma.core.localmodel

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LocalModelBusyException : IOException("The local model is busy")

class LocalModelSession(private val lowMemory: () -> Boolean) {
    constructor(memoryMonitor: SystemMemoryMonitor) : this(lowMemory = memoryMonitor::isLowMemoryDevice) {
        memoryMonitor.registerPressureListener(::releaseIdle)
    }

    enum class Model { Embedding, Generation }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Model.entries.associateWith { Slot() }
    private val lowMemoryMutex = Mutex()
    private val stateLock = Any()
    private val generationLeases = MutableStateFlow(0)
    private var generationLeaseCount = 0

    suspend fun <T> use(
        model: Model,
        idleMillis: Long?,
        onClose: () -> Unit,
        waitForGeneration: Boolean = false,
        block: suspend () -> T,
    ): T {
        val isLowMemory = lowMemory()
        if (isLowMemory) {
            return if (model == Model.Embedding) {
                useEmbeddingLowMemory(idleMillis, onClose, waitForGeneration, block)
            } else {
                lowMemoryMutex.withLock {
                    release(Model.Embedding)
                    useSlot(Model.Generation, idleMillis, onClose, block)
                }
            }
        }
        if (model == Model.Embedding && waitForGeneration) {
            generationLeases.first { it == 0 }
        }
        return useSlot(model, idleMillis, onClose, block)
    }

    suspend fun <T> leaseGeneration(block: suspend () -> T): T {
        val generationSlot = slots.getValue(Model.Generation)
        synchronized(stateLock) {
            generationLeaseCount += 1
            generationLeases.value = generationLeaseCount
            generationSlot.idle?.cancel()
            generationSlot.idle = null
        }
        try {
            return block()
        } finally {
            synchronized(stateLock) {
                generationLeaseCount -= 1
                generationLeases.value = generationLeaseCount
                if (generationLeaseCount == 0) {
                    generationSlot.idleMillis?.let { scheduleIdleLocked(Model.Generation, generationSlot, it) }
                }
            }
        }
    }

    suspend fun release(model: Model) {
        val slot = slots.getValue(model)
        slot.mutex.withLock {
            val closing = synchronized(stateLock) {
                slot.idle?.cancel()
                slot.idle = null
                slot.idleMillis = null
                slot.takeClose()
            }
            closing?.invoke()
        }
    }

    fun releaseIdle() {
        Model.entries.forEach { model ->
            scope.launch {
                val slot = slots.getValue(model)
                if (!slot.mutex.tryLock()) return@launch
                try {
                    val closing = synchronized(stateLock) {
                        if (model == Model.Generation && generationLeaseCount > 0) return@launch
                        slot.idle?.cancel()
                        slot.idle = null
                        slot.idleMillis = null
                        slot.takeClose()
                    }
                    runCatching { closing?.invoke() }
                } finally {
                    slot.mutex.unlock()
                }
            }
        }
    }

    private suspend fun <T> useEmbeddingLowMemory(
        idleMillis: Long?,
        onClose: () -> Unit,
        waitForGeneration: Boolean,
        block: suspend () -> T,
    ): T {
        if (!waitForGeneration) {
            if (generationLeases.value > 0) throw LocalModelBusyException()
            return lowMemoryMutex.withLock {
                if (!evictGenerationIfUnleased()) throw LocalModelBusyException()
                useSlot(Model.Embedding, idleMillis, onClose, block)
            }
        }
        while (true) {
            generationLeases.first { it == 0 }
            lowMemoryMutex.withLock {
                if (evictGenerationIfUnleased()) {
                    return useSlot(Model.Embedding, idleMillis, onClose, block)
                }
            }
        }
    }

    private suspend fun evictGenerationIfUnleased(): Boolean {
        val slot = slots.getValue(Model.Generation)
        return slot.mutex.withLock {
            val closing = synchronized(stateLock) {
                if (generationLeaseCount > 0) return@withLock false
                slot.idle?.cancel()
                slot.idle = null
                slot.idleMillis = null
                slot.takeClose()
            }
            closing?.invoke()
            true
        }
    }

    private suspend fun <T> useSlot(
        model: Model,
        idleMillis: Long?,
        onClose: () -> Unit,
        block: suspend () -> T,
    ): T {
        val slot = slots.getValue(model)
        return slot.mutex.withLock {
            synchronized(stateLock) {
                slot.idle?.cancel()
                slot.idle = null
                slot.idleMillis = null
            }
            slot.close = onClose
            var failed = false
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                failed = true
                runCatching { slot.takeClose()?.invoke() }.exceptionOrNull()?.let(error::addSuppressed)
                throw error
            } finally {
                synchronized(stateLock) {
                    if (failed || idleMillis == null) {
                        slot.idle?.cancel()
                        slot.idle = null
                        slot.idleMillis = null
                    } else {
                        slot.idleMillis = idleMillis
                        if (!(model == Model.Generation && generationLeaseCount > 0)) {
                            scheduleIdleLocked(model, slot, idleMillis)
                        }
                    }
                }
            }
        }
    }

    private fun scheduleIdleLocked(model: Model, slot: Slot, millis: Long) {
        slot.idle?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            delay(millis)
            slot.mutex.withLock {
                val closing = synchronized(stateLock) {
                    if (slot.idle !== currentJob) return@withLock
                    if (model == Model.Generation && generationLeaseCount > 0) return@withLock
                    slot.idle = null
                    slot.idleMillis = null
                    slot.takeClose()
                }
                runCatching { closing?.invoke() }
            }
        }
        slot.idle = job
        job.start()
    }

    private class Slot {
        val mutex = Mutex()
        var close: (() -> Unit)? = null
        var idle: Job? = null
        var idleMillis: Long? = null

        fun takeClose(): (() -> Unit)? {
            val closing = close
            close = null
            return closing
        }
    }
}

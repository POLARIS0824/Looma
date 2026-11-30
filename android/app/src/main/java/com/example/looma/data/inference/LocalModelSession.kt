package com.example.looma.data.inference

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class LocalModelBusyException : IOException("The local model is busy")

internal class LocalModelSession(private val lowMemory: () -> Boolean = { false }) {
    enum class Model { Embedding, Generation }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Model.entries.associateWith { Slot() }
    private val generationLeases = MutableStateFlow(0)

    suspend fun <T> use(
        model: Model,
        idleMillis: Long?,
        onClose: () -> Unit,
        waitForGeneration: Boolean = false,
        block: suspend () -> T,
    ): T {
        if (model == Model.Embedding) {
            if (waitForGeneration) {
                generationLeases.first { it == 0 }
            } else if (lowMemory() && generationLeases.value > 0) {
                throw LocalModelBusyException()
            }
            if (lowMemory()) release(Model.Generation)
        } else if (lowMemory()) {
            release(Model.Embedding)
        }
        val slot = slots.getValue(model)
        return slot.mutex.withLock {
            slot.idle?.cancel()
            slot.close = onClose
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                runCatching { slot.closeActive() }.exceptionOrNull()?.let(error::addSuppressed)
                throw error
            } finally {
                if (idleMillis != null && !(model == Model.Generation && generationLeases.value > 0)) {
                    slot.scheduleIdle(idleMillis)
                }
                slot.idleMillis = idleMillis
            }
        }
    }

    suspend fun <T> leaseGeneration(block: suspend () -> T): T {
        generationLeases.update { it + 1 }
        slots.getValue(Model.Generation).idle?.cancel()
        try {
            return block()
        } finally {
            if (generationLeases.updateAndGet { it - 1 } == 0) {
                val slot = slots.getValue(Model.Generation)
                slot.idleMillis?.let { slot.scheduleIdle(it) }
            }
        }
    }

    suspend fun release(model: Model) {
        val slot = slots.getValue(model)
        slot.mutex.withLock {
            slot.idle?.cancel()
            slot.closeActive()
        }
    }

    fun releaseIdle() {
        scope.launch {
            Model.entries.forEach { model ->
                if (model == Model.Generation && generationLeases.value > 0) return@forEach
                release(model)
            }
        }
    }

    private inner class Slot {
        val mutex = Mutex()
        var close: (() -> Unit)? = null
        var idle: Job? = null
        var idleMillis: Long? = null

        fun closeActive() {
            val closing = close
            close = null
            closing?.invoke()
        }

        fun scheduleIdle(millis: Long) {
            idle?.cancel()
            idle = scope.launch {
                delay(millis)
                mutex.withLock { closeActive() }
            }
        }
    }
}

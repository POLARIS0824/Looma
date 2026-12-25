package com.example.looma.core.work

import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface DesktopWorkState {
    data object Idle : DesktopWorkState
    data object Queued : DesktopWorkState
    data class Running(
        val completed: Int = 0,
        val total: Int = 0,
        val phase: String? = null,
    ) : DesktopWorkState
    data object Succeeded : DesktopWorkState
    data class Failed(val error: Throwable? = null) : DesktopWorkState
    data class Cancelled(val vaultChanged: Boolean = false) : DesktopWorkState
}

fun interface WorkProgressReporter {
    suspend fun report(completed: Int, total: Int, phase: String?)
}

fun isRetryableWorkError(error: Throwable): Boolean = when (error) {
    is CancellationException -> false
    is NonRetryableWorkException -> false
    is S3Exception -> error.kind == S3ErrorKind.Network ||
        error.kind == S3ErrorKind.RateLimited ||
        error.kind == S3ErrorKind.ServerError
    is IOException -> true
    else -> false
}

class DesktopWorkRunner(
    parentScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val initialBackoff: Duration = DEFAULT_INITIAL_BACKOFF,
    private val backoffMultiplier: Double = DEFAULT_BACKOFF_MULTIPLIER,
    private val delayFn: suspend (Duration) -> Unit = { delay(it) },
    private val retryClassifier: (Throwable) -> Boolean = ::isRetryableWorkError,
) {
    private val supervisor = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + supervisor)
    private val slotsLock = Any()
    private val slots = LinkedHashMap<String, KeySlot>()
    private val _activeWork = MutableStateFlow<List<ActiveBackgroundWork>>(emptyList())

    val activeWork: StateFlow<List<ActiveBackgroundWork>> = _activeWork.asStateFlow()

    fun observe(key: String): StateFlow<DesktopWorkState> = synchronized(slotsLock) {
        slotLocked(key).state.asStateFlow()
    }

    fun hasQueued(key: String): Boolean = synchronized(slotsLock) {
        val slot = slots[key] ?: return false
        slot.entries.removeAll { !it.job.isActive }
        slot.entries.size > 1 || slot.state.value == DesktopWorkState.Queued
    }

    fun enqueue(
        key: String,
        policy: UniqueWorkPolicy,
        kind: BackgroundWorkKind = BackgroundWorkKind.Sync,
        title: String = key,
        block: suspend (WorkProgressReporter) -> Unit,
    ): Boolean {
        val toCancel: List<Job>
        val job: Job
        synchronized(slotsLock) {
            val slot = slotLocked(key)
            slot.entries.removeAll { !it.job.isActive }
            if (policy == UniqueWorkPolicy.KEEP && slot.entries.isNotEmpty()) {
                return false
            }
            if (policy == UniqueWorkPolicy.REPLACE) {
                slot.generation++
                toCancel = slot.entries.map { it.job }
                slot.entries.clear()
            } else {
                toCancel = emptyList()
            }
            val generation = slot.generation
            slot.kind = kind
            slot.title = title
            lateinit var launched: Job
            launched = scope.launch(start = CoroutineStart.LAZY) {
                executeJob(slot, launched, generation, block)
            }
            job = launched
            slot.entries.addLast(JobEntry(job, generation))
            if (slot.entries.size == 1) {
                slot.state.value = DesktopWorkState.Queued
            }
            refreshActiveWorkLocked()
        }
        toCancel.forEach { it.cancel() }
        job.start()
        return true
    }

    fun cancel(key: String) {
        val toCancel = synchronized(slotsLock) {
            val slot = slots[key] ?: return
            slot.generation++
            val jobs = slot.entries.map { it.job }
            slot.entries.clear()
            slot.state.value = DesktopWorkState.Cancelled(vaultChanged = false)
            refreshActiveWorkLocked()
            jobs
        }
        toCancel.forEach { it.cancel() }
    }

    fun prune(key: String) {
        synchronized(slotsLock) {
            val slot = slots[key] ?: return
            slot.entries.removeAll { !it.job.isActive }
            if (slot.entries.isEmpty()) {
                slot.state.value = DesktopWorkState.Idle
                refreshActiveWorkLocked()
            }
        }
    }

    fun close() {
        val allJobs = synchronized(slotsLock) {
            val jobs = mutableListOf<Job>()
            for (slot in slots.values) {
                slot.generation++
                jobs += slot.entries.map { it.job }
                slot.entries.clear()
                if (slot.state.value is DesktopWorkState.Queued || slot.state.value is DesktopWorkState.Running) {
                    slot.state.value = DesktopWorkState.Cancelled(vaultChanged = false)
                }
            }
            refreshActiveWorkLocked()
            jobs
        }
        allJobs.forEach { it.cancel() }
        supervisor.cancel()
    }

    private suspend fun executeJob(
        slot: KeySlot,
        currentJob: Job,
        generation: Long,
        block: suspend (WorkProgressReporter) -> Unit,
    ) {
        try {
            slot.mutex.withLock {
                coroutineContext.ensureActive()
                val stale = synchronized(slotsLock) {
                    if (slot.generation != generation) {
                        true
                    } else {
                        slot.state.value = DesktopWorkState.Running()
                        refreshActiveWorkLocked()
                        false
                    }
                }
                if (stale) return@withLock

                var attempt = 0
                while (true) {
                    coroutineContext.ensureActive()
                    try {
                        block(
                            WorkProgressReporter { completed, total, phase ->
                                coroutineContext.ensureActive()
                                synchronized(slotsLock) {
                                    if (slot.generation == generation) {
                                        slot.state.value = DesktopWorkState.Running(
                                            completed = completed,
                                            total = total,
                                            phase = phase,
                                        )
                                        refreshActiveWorkLocked()
                                    }
                                }
                            },
                        )
                        break
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        coroutineContext.ensureActive()
                        if (retryClassifier(error) && attempt < maxRetries) {
                            val backoff = backoffFor(attempt)
                            attempt++
                            delayFn(backoff)
                        } else {
                            throw error
                        }
                    }
                }

                synchronized(slotsLock) {
                    slot.entries.removeAll { it.job === currentJob }
                    if (slot.generation == generation) {
                        slot.state.value = if (slot.entries.any { it.job.isActive }) {
                            DesktopWorkState.Queued
                        } else {
                            DesktopWorkState.Succeeded
                        }
                        refreshActiveWorkLocked()
                    }
                }
            }
        } catch (error: CancellationException) {
            synchronized(slotsLock) {
                slot.entries.removeAll { it.job === currentJob }
                if (slot.generation == generation) {
                    if (slot.entries.none { it.job.isActive }) {
                        slot.state.value = DesktopWorkState.Cancelled(vaultChanged = false)
                    }
                    refreshActiveWorkLocked()
                }
            }
            throw error
        } catch (error: Throwable) {
            synchronized(slotsLock) {
                slot.entries.removeAll { it.job === currentJob }
                if (slot.generation == generation) {
                    val hasMore = slot.entries.any { it.job.isActive }
                    slot.state.value = when {
                        hasMore -> DesktopWorkState.Queued
                        error is VaultChangedWorkException -> DesktopWorkState.Cancelled(vaultChanged = true)
                        else -> DesktopWorkState.Failed(error)
                    }
                    refreshActiveWorkLocked()
                }
            }
        }
    }

    private fun backoffFor(attempt: Int): Duration =
        initialBackoff * backoffMultiplier.pow(attempt.toDouble())

    private fun slotLocked(key: String): KeySlot =
        slots.getOrPut(key) { KeySlot(key) }

    private fun refreshActiveWorkLocked() {
        val active = buildList {
            for (slot in slots.values) {
                val status = when (val current = slot.state.value) {
                    DesktopWorkState.Queued -> BackgroundWorkStatus.Queued
                    is DesktopWorkState.Running -> BackgroundWorkStatus.Running(
                        completed = current.completed,
                        total = current.total,
                        label = current.phase,
                    )
                    else -> null
                } ?: continue
                val key = slot.key
                add(
                    ActiveBackgroundWork(
                        key = key,
                        kind = slot.kind,
                        title = slot.title,
                        status = status,
                        cancel = { cancel(key) },
                    ),
                )
            }
        }
        _activeWork.value = active
    }

    private data class JobEntry(
        val job: Job,
        val generation: Long,
    )

    private class KeySlot(val key: String) {
        val mutex = Mutex()
        val state = MutableStateFlow<DesktopWorkState>(DesktopWorkState.Idle)
        val entries = ArrayDeque<JobEntry>()
        var generation: Long = 0L
        var kind: BackgroundWorkKind = BackgroundWorkKind.Sync
        var title: String = key
    }

    companion object {
        const val DEFAULT_MAX_RETRIES = 2
        val DEFAULT_INITIAL_BACKOFF: Duration = 1.seconds
        const val DEFAULT_BACKOFF_MULTIPLIER = 2.0
    }
}

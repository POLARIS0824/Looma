package com.example.looma.core.work

import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
    private val maxBackoff: Duration = DEFAULT_MAX_BACKOFF,
    private val offlinePollInterval: Duration = DEFAULT_OFFLINE_POLL_INTERVAL,
    private val delayFn: suspend (Duration) -> Unit = { delay(it) },
    private val retryClassifier: (Throwable) -> Boolean = ::isRetryableWorkError,
    private val connectivityMonitor: DesktopConnectivityMonitor = DefaultDesktopConnectivityMonitor(),
    private val intentStore: DesktopWorkIntentStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val supervisor = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + supervisor)
    private val slotsLock = Any()
    private val slots = LinkedHashMap<String, KeySlot>()
    private val _activeWork = MutableStateFlow<List<ActiveBackgroundWork>>(emptyList())
    private val reevaluationEpoch = MutableStateFlow(0L)

    val activeWork: StateFlow<List<ActiveBackgroundWork>> = _activeWork.asStateFlow()

    init {
        scope.launch {
            connectivityMonitor.connectivityChanges.collect { connected ->
                if (connected) {
                    reevaluateNetworkWork()
                }
            }
        }
    }

    fun reevaluateNetworkWork() {
        reevaluationEpoch.update { it + 1L }
    }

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
        requiresNetwork: Boolean = false,
        onTerminalFailure: (suspend (Throwable) -> Unit)? = null,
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
                executeJob(slot, launched, generation, requiresNetwork, onTerminalFailure, block)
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
            val slot = slots[key]
            if (slot == null) {
                emptyList()
            } else {
                slot.generation++
                val jobs = slot.entries.map { it.job }
                slot.entries.clear()
                slot.state.value = DesktopWorkState.Cancelled(vaultChanged = false)
                refreshActiveWorkLocked()
                jobs
            }
        }
        toCancel.forEach { it.cancel() }
        val store = intentStore
        if (store != null) {
            scope.launch(ioDispatcher + NonCancellable) {
                store.remove(key)
            }
        }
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
        requiresNetwork: Boolean,
        onTerminalFailure: (suspend (Throwable) -> Unit)?,
        block: suspend (WorkProgressReporter) -> Unit,
    ) {
        try {
            slot.mutex.withLock {
                coroutineContext.ensureActive()
                val stale = synchronized(slotsLock) {
                    if (slot.generation != generation) {
                        true
                    } else {
                        if (!requiresNetwork) {
                            slot.state.value = DesktopWorkState.Running()
                            refreshActiveWorkLocked()
                        }
                        false
                    }
                }
                if (stale) return@withLock

                var attempt = 0
                while (true) {
                    coroutineContext.ensureActive()
                    if (requiresNetwork) {
                        val waitedOffline = awaitConnectivity(slot, generation)
                        if (waitedOffline) {
                            attempt = 0
                        }
                        val becameStale = synchronized(slotsLock) {
                            if (slot.generation != generation) {
                                true
                            } else {
                                slot.state.value = DesktopWorkState.Running()
                                refreshActiveWorkLocked()
                                false
                            }
                        }
                        if (becameStale) return@withLock
                    }
                    val epochBeforeAttempt = reevaluationEpoch.value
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
                        if (requiresNetwork && retryClassifier(error)) {
                            val connected = withContext(ioDispatcher) {
                                connectivityMonitor.isConnected()
                            }
                            if (!connected) {
                                synchronized(slotsLock) {
                                    if (slot.generation == generation) {
                                        slot.state.value = DesktopWorkState.Queued
                                        refreshActiveWorkLocked()
                                    }
                                }
                                attempt = 0
                                awaitConnectivity(slot, generation)
                            } else if (attempt < maxRetries) {
                                synchronized(slotsLock) {
                                    if (slot.generation == generation) {
                                        slot.state.value = DesktopWorkState.Queued
                                        refreshActiveWorkLocked()
                                    }
                                }
                                val backoff = backoffFor(attempt)
                                attempt++
                                awaitDelayOrSignal(backoff, epochBeforeAttempt)
                            } else {
                                throw error
                            }
                        } else if (!requiresNetwork && retryClassifier(error) && attempt < maxRetries) {
                            val backoff = backoffFor(attempt)
                            attempt++
                            delayFn(backoff)
                        } else {
                            throw error
                        }
                    }
                }

                removePersistedIntentIfFinal(slot, currentJob, generation)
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
            if (error !is VaultChangedWorkException && onTerminalFailure != null) {
                val shouldNotify = synchronized(slotsLock) {
                    slot.generation == generation
                }
                if (shouldNotify) {
                    try {
                        withContext(NonCancellable) {
                            onTerminalFailure(error)
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                    }
                }
            }
            removePersistedIntentIfFinal(slot, currentJob, generation)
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

    private suspend fun awaitConnectivity(slot: KeySlot, generation: Long): Boolean {
        var waited = false
        while (true) {
            coroutineContext.ensureActive()
            val epochBefore = reevaluationEpoch.value
            val connected = withContext(ioDispatcher) {
                connectivityMonitor.isConnected()
            }
            if (connected) {
                return waited
            }
            waited = true
            synchronized(slotsLock) {
                if (slot.generation == generation && slot.state.value != DesktopWorkState.Queued) {
                    slot.state.value = DesktopWorkState.Queued
                    refreshActiveWorkLocked()
                }
            }
            awaitDelayOrSignal(offlinePollInterval, epochBefore)
        }
    }

    private suspend fun awaitDelayOrSignal(duration: Duration, epochBefore: Long) {
        if (reevaluationEpoch.value > epochBefore) return
        val done = CompletableDeferred<Unit>()
        coroutineScope {
            val delayJob = launch {
                delayFn(duration)
                done.complete(Unit)
            }
            val signalJob = launch {
                reevaluationEpoch.first { it > epochBefore }
                done.complete(Unit)
            }
            try {
                done.await()
            } finally {
                delayJob.cancel()
                signalJob.cancel()
            }
        }
    }

    private suspend fun removePersistedIntentIfFinal(
        slot: KeySlot,
        currentJob: Job,
        generation: Long,
    ) {
        val store = intentStore ?: return
        val isFinal = synchronized(slotsLock) {
            slot.generation == generation && slot.entries.none { it.job !== currentJob && it.job.isActive }
        }
        if (isFinal) {
            withContext(ioDispatcher + NonCancellable) {
                store.remove(slot.key)
            }
        }
    }

    private fun backoffFor(attempt: Int): Duration {
        val scaled = initialBackoff * backoffMultiplier.pow(attempt.coerceAtMost(MAX_BACKOFF_EXPONENT).toDouble())
        return if (scaled.isInfinite() || scaled > maxBackoff) maxBackoff else scaled
    }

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
        val DEFAULT_MAX_BACKOFF: Duration = 60.seconds
        val DEFAULT_OFFLINE_POLL_INTERVAL: Duration = 5.seconds
        private const val MAX_BACKOFF_EXPONENT = 30
    }
}

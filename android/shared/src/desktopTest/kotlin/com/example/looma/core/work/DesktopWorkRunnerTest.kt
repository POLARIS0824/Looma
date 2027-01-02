package com.example.looma.core.work

import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.feature.search.data.semantic.SemanticModelMissingException
import com.example.looma.feature.search.data.semantic.SemanticVaultChangedException
import com.example.looma.feature.sync.data.SyncVaultChangedException
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopWorkRunnerTest {

    @Test
    fun keepPolicyIgnoresDuplicateWhileActiveAndAllowsAfterCompletion() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        try {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val runs = AtomicInteger(0)

            assertTrue(
                runner.enqueue("sync-1", UniqueWorkPolicy.KEEP) {
                    runs.incrementAndGet()
                    started.complete(Unit)
                    release.await()
                },
            )
            withTimeout(5_000) { started.await() }

            assertFalse(
                runner.enqueue("sync-1", UniqueWorkPolicy.KEEP) {
                    runs.incrementAndGet()
                },
            )

            release.complete(Unit)
            withTimeout(5_000) {
                runner.observe("sync-1").first { it == DesktopWorkState.Succeeded }
            }
            assertEquals(1, runs.get())

            assertTrue(
                runner.enqueue("sync-1", UniqueWorkPolicy.KEEP) {
                    runs.incrementAndGet()
                },
            )
            withTimeout(5_000) {
                runner.observe("sync-1").first { it == DesktopWorkState.Succeeded }
            }
            assertEquals(2, runs.get())
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun replacePolicyCancelsActiveWorkAndRunsReplacementSerially() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        try {
            val firstStarted = CompletableDeferred<Unit>()
            val firstCancelled = CompletableDeferred<Unit>()
            val secondCompleted = CompletableDeferred<Unit>()
            val concurrentActive = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)

            runner.enqueue("index-1", UniqueWorkPolicy.REPLACE) {
                val active = concurrentActive.incrementAndGet()
                maxConcurrent.accumulateAndGet(active, ::maxOf)
                try {
                    firstStarted.complete(Unit)
                    awaitCancellation()
                } finally {
                    concurrentActive.decrementAndGet()
                    firstCancelled.complete(Unit)
                }
            }
            withTimeout(5_000) { firstStarted.await() }

            runner.enqueue("index-1", UniqueWorkPolicy.REPLACE) { reporter ->
                val active = concurrentActive.incrementAndGet()
                maxConcurrent.accumulateAndGet(active, ::maxOf)
                try {
                    reporter.report(1, 1, null)
                    secondCompleted.complete(Unit)
                } finally {
                    concurrentActive.decrementAndGet()
                }
            }

            withTimeout(5_000) { firstCancelled.await() }
            withTimeout(5_000) { secondCompleted.await() }
            withTimeout(5_000) {
                runner.observe("index-1").first { it == DesktopWorkState.Succeeded }
            }
            assertEquals(1, maxConcurrent.get())
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun appendOrReplaceRunsWorkSequentiallyWithoutOverlap() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        try {
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val order = CopyOnWriteArrayList<String>()

            runner.enqueue("index-append", UniqueWorkPolicy.APPEND_OR_REPLACE) {
                order.add("first-start")
                firstStarted.complete(Unit)
                releaseFirst.await()
                order.add("first-end")
            }
            withTimeout(5_000) { firstStarted.await() }

            runner.enqueue("index-append", UniqueWorkPolicy.APPEND_OR_REPLACE) {
                order.add("second-start")
                order.add("second-end")
            }
            assertTrue(runner.hasQueued("index-append"))

            releaseFirst.complete(Unit)
            withTimeout(5_000) {
                runner.observe("index-append").first { it == DesktopWorkState.Succeeded && order.size == 4 }
            }
            assertEquals(listOf("first-start", "first-end", "second-start", "second-end"), order)
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun activeWorkCancelHookCancelsRunningCoroutineJob(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        try {
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()

            runner.enqueue(
                key = "download-model",
                policy = UniqueWorkPolicy.KEEP,
                kind = BackgroundWorkKind.GenerationModelDownload,
                title = "Gemma",
            ) { reporter ->
                reporter.report(25, 100, null)
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }

            withTimeout(5_000) { started.await() }
            val active = withTimeout(5_000) {
                runner.activeWork.first { list -> list.any { it.key == "download-model" } }
            }
            val item = active.single { it.key == "download-model" }
            assertEquals("Gemma", item.title)

            item.cancel()

            withTimeout(5_000) { cancelled.await() }
            withTimeout(5_000) {
                runner.observe("download-model").first { it == DesktopWorkState.Cancelled(vaultChanged = false) }
            }
            withTimeout(5_000) {
                runner.activeWork.first { it.isEmpty() }
            }
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun retriesTransientErrorsUpToTwoAttemptsWithExponentialBackoff() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val recordedDelays = CopyOnWriteArrayList<Duration>()
        val runner = DesktopWorkRunner(
            parentScope = scope,
            maxRetries = 2,
            initialBackoff = 1.seconds,
            backoffMultiplier = 2.0,
            delayFn = { recordedDelays.add(it) },
        )
        try {
            val transientErrors = listOf(
                S3Exception(kind = S3ErrorKind.Network, message = "network"),
                S3Exception(kind = S3ErrorKind.RateLimited, message = "rate"),
                S3Exception(kind = S3ErrorKind.ServerError, message = "server"),
                IOException("io"),
            )

            for ((index, error) in transientErrors.withIndex()) {
                recordedDelays.clear()
                val attempts = AtomicInteger(0)
                val key = "retry-fail-$index"
                runner.enqueue(key, UniqueWorkPolicy.REPLACE) {
                    attempts.incrementAndGet()
                    throw error
                }
                val state = withTimeout(5_000) {
                    runner.observe(key).first { it is DesktopWorkState.Failed }
                }
                assertTrue(state is DesktopWorkState.Failed)
                assertEquals(3, attempts.get())
                assertEquals(listOf(1.seconds, 2.seconds), recordedDelays.toList())
            }

            recordedDelays.clear()
            val recoverAttempts = AtomicInteger(0)
            runner.enqueue("retry-succeed", UniqueWorkPolicy.REPLACE) {
                if (recoverAttempts.incrementAndGet() <= 2) {
                    throw IOException("transient")
                }
            }
            withTimeout(5_000) {
                runner.observe("retry-succeed").first { it == DesktopWorkState.Succeeded }
            }
            assertEquals(3, recoverAttempts.get())
            assertEquals(listOf(1.seconds, 2.seconds), recordedDelays.toList())
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun nonRetryableExceptionsFailImmediatelyWithoutBackoff() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val recordedDelays = CopyOnWriteArrayList<Duration>()
        val runner = DesktopWorkRunner(
            parentScope = scope,
            delayFn = { recordedDelays.add(it) },
        )
        try {
            val nonRetryableS3 = S3Exception(kind = S3ErrorKind.InvalidConfig, message = "bad config")
            val s3Attempts = AtomicInteger(0)
            runner.enqueue("non-retry-s3", UniqueWorkPolicy.REPLACE) {
                s3Attempts.incrementAndGet()
                throw nonRetryableS3
            }
            withTimeout(5_000) {
                runner.observe("non-retry-s3").first { it is DesktopWorkState.Failed }
            }
            assertEquals(1, s3Attempts.get())
            assertTrue(recordedDelays.isEmpty())

            val missingModelAttempts = AtomicInteger(0)
            runner.enqueue("non-retry-missing-model", UniqueWorkPolicy.REPLACE) {
                missingModelAttempts.incrementAndGet()
                throw SemanticModelMissingException()
            }
            withTimeout(5_000) {
                runner.observe("non-retry-missing-model").first { it is DesktopWorkState.Failed }
            }
            assertEquals(1, missingModelAttempts.get())
            assertTrue(recordedDelays.isEmpty())

            val syncVaultChangedAttempts = AtomicInteger(0)
            runner.enqueue("non-retry-sync-vault", UniqueWorkPolicy.REPLACE) {
                syncVaultChangedAttempts.incrementAndGet()
                throw SyncVaultChangedException()
            }
            val syncVaultState = withTimeout(5_000) {
                runner.observe("non-retry-sync-vault").first { it is DesktopWorkState.Cancelled }
            }
            assertEquals(DesktopWorkState.Cancelled(vaultChanged = true), syncVaultState)
            assertEquals(1, syncVaultChangedAttempts.get())
            assertTrue(recordedDelays.isEmpty())

            val semanticVaultChangedAttempts = AtomicInteger(0)
            runner.enqueue("non-retry-semantic-vault", UniqueWorkPolicy.REPLACE) {
                semanticVaultChangedAttempts.incrementAndGet()
                throw SemanticVaultChangedException()
            }
            val semanticVaultState = withTimeout(5_000) {
                runner.observe("non-retry-semantic-vault").first { it is DesktopWorkState.Cancelled }
            }
            assertEquals(DesktopWorkState.Cancelled(vaultChanged = true), semanticVaultState)
            assertEquals(1, semanticVaultChangedAttempts.get())
            assertTrue(recordedDelays.isEmpty())
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun networkJobStaysQueuedWhileOfflineAndCompletesWhenConnectivityReturns() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val online = AtomicBoolean(false)
        val connectivityFlow = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
        val monitor = object : DesktopConnectivityMonitor {
            override fun isConnected(): Boolean = online.get()
            override val connectivityChanges: Flow<Boolean> = connectivityFlow
        }
        val runs = AtomicInteger(0)
        val runner = DesktopWorkRunner(
            parentScope = scope,
            offlinePollInterval = 1.hours,
            connectivityMonitor = monitor,
        )
        try {
            runner.enqueue("net-offline", UniqueWorkPolicy.KEEP, requiresNetwork = true) {
                runs.incrementAndGet()
            }
            withTimeout(5_000) {
                runner.observe("net-offline").first { it == DesktopWorkState.Queued }
            }
            delay(50)
            assertEquals(DesktopWorkState.Queued, runner.observe("net-offline").value)
            assertEquals(0, runs.get())

            online.set(true)
            connectivityFlow.emit(true)
            withTimeout(5_000) {
                runner.observe("net-offline").first { it == DesktopWorkState.Succeeded }
            }
            assertEquals(1, runs.get())
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun networkJobUsesBoundedExponentialBackoffBeyondThreeSecondsAndRecovers() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val recordedDelays = CopyOnWriteArrayList<Duration>()
        val monitor = object : DesktopConnectivityMonitor {
            override fun isConnected(): Boolean = true
        }
        val runner = DesktopWorkRunner(
            parentScope = scope,
            maxRetries = 4,
            initialBackoff = 1.seconds,
            backoffMultiplier = 2.0,
            maxBackoff = 4.seconds,
            delayFn = { recordedDelays.add(it) },
            connectivityMonitor = monitor,
        )
        try {
            val attempts = AtomicInteger(0)
            runner.enqueue("net-backoff", UniqueWorkPolicy.REPLACE, requiresNetwork = true) {
                when (attempts.incrementAndGet()) {
                    1 -> throw S3Exception(kind = S3ErrorKind.Network, message = "net")
                    2 -> throw S3Exception(kind = S3ErrorKind.RateLimited, message = "rate")
                    3 -> throw S3Exception(kind = S3ErrorKind.ServerError, message = "503")
                    4 -> throw IOException("io")
                    else -> Unit
                }
            }
            withTimeout(5_000) {
                runner.observe("net-backoff").first { it == DesktopWorkState.Succeeded }
            }
            assertEquals(5, attempts.get())
            assertEquals(
                listOf(1.seconds, 2.seconds, 4.seconds, 4.seconds),
                recordedDelays.toList(),
            )
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun networkJobFailsAfterMaxRetriesConsecutiveRetryableErrorsWhileOnline() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val recordedDelays = CopyOnWriteArrayList<Duration>()
        val terminalFailures = CopyOnWriteArrayList<Throwable>()
        val monitor = object : DesktopConnectivityMonitor {
            override fun isConnected(): Boolean = true
        }
        val runner = DesktopWorkRunner(
            parentScope = scope,
            maxRetries = 2,
            initialBackoff = 1.seconds,
            backoffMultiplier = 2.0,
            maxBackoff = 60.seconds,
            delayFn = { recordedDelays.add(it) },
            connectivityMonitor = monitor,
        )
        try {
            val attempts = AtomicInteger(0)
            runner.enqueue(
                key = "net-exhaust",
                policy = UniqueWorkPolicy.REPLACE,
                requiresNetwork = true,
                onTerminalFailure = { error -> terminalFailures.add(error) },
            ) {
                attempts.incrementAndGet()
                throw S3Exception(kind = S3ErrorKind.Network, message = "unreachable")
            }
            val finalState = withTimeout(5_000) {
                runner.observe("net-exhaust").first { it is DesktopWorkState.Failed }
            }
            assertTrue(finalState is DesktopWorkState.Failed)
            assertEquals(3, attempts.get())
            assertEquals(listOf(1.seconds, 2.seconds), recordedDelays.toList())
            assertEquals(1, terminalFailures.size)
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun networkJobPausesInQueuedWhenOfflineAndResetsRetriesOnReconnect() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val online = AtomicBoolean(true)
        val connectivityFlow = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
        val recordedDelays = CopyOnWriteArrayList<Duration>()
        val pausedOffline = CompletableDeferred<Unit>()
        val monitor = object : DesktopConnectivityMonitor {
            override fun isConnected(): Boolean = online.get()
            override val connectivityChanges: Flow<Boolean> = connectivityFlow
        }
        val runner = DesktopWorkRunner(
            parentScope = scope,
            maxRetries = 2,
            initialBackoff = 1.seconds,
            backoffMultiplier = 2.0,
            maxBackoff = 60.seconds,
            offlinePollInterval = 1.hours,
            delayFn = { duration ->
                if (duration == 1.hours) {
                    pausedOffline.complete(Unit)
                    delay(duration)
                } else {
                    recordedDelays.add(duration)
                }
            },
            connectivityMonitor = monitor,
        )
        try {
            val attempts = AtomicInteger(0)
            runner.enqueue("net-offline-reset", UniqueWorkPolicy.REPLACE, requiresNetwork = true) {
                when (attempts.incrementAndGet()) {
                    1 -> throw IOException("first transient error while online")
                    2 -> {
                        online.set(false)
                        throw IOException("went offline mid-request")
                    }
                    3 -> throw IOException("first error after reconnect")
                    4 -> throw IOException("second error after reconnect")
                    else -> Unit
                }
            }
            withTimeout(5_000) { pausedOffline.await() }
            assertEquals(DesktopWorkState.Queued, runner.observe("net-offline-reset").value)
            assertEquals(2, attempts.get())

            delay(50)
            assertEquals(DesktopWorkState.Queued, runner.observe("net-offline-reset").value)
            assertEquals(2, attempts.get())

            online.set(true)
            connectivityFlow.emit(true)
            withTimeout(5_000) {
                runner.observe("net-offline-reset").first { it == DesktopWorkState.Succeeded }
            }
            assertEquals(5, attempts.get())
            assertEquals(listOf(1.seconds, 1.seconds, 2.seconds), recordedDelays.toList())
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun reevaluateNetworkWorkImmediatelyWakesBackedOffNetworkJob() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val enteredBackoff = CompletableDeferred<Unit>()
        val monitor = object : DesktopConnectivityMonitor {
            override fun isConnected(): Boolean = true
        }
        val runner = DesktopWorkRunner(
            parentScope = scope,
            initialBackoff = 1.hours,
            maxBackoff = 1.hours,
            delayFn = { duration ->
                enteredBackoff.complete(Unit)
                delay(duration)
            },
            connectivityMonitor = monitor,
        )
        try {
            val attempts = AtomicInteger(0)
            runner.enqueue("net-focus-wake", UniqueWorkPolicy.REPLACE, requiresNetwork = true) {
                if (attempts.incrementAndGet() == 1) {
                    throw IOException("transient disconnect")
                }
            }
            withTimeout(5_000) { enteredBackoff.await() }
            assertEquals(DesktopWorkState.Queued, runner.observe("net-focus-wake").value)

            runner.reevaluateNetworkWork()
            withTimeout(5_000) {
                runner.observe("net-focus-wake").first { it == DesktopWorkState.Succeeded }
            }
            assertEquals(2, attempts.get())
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun intentStoreClearedOnCompletionNonRetryableFailureAndCancelButPreservedOnClose() = runBlocking {
        val tempDir = Files.createTempDirectory("looma-runner-intent-").toFile()
        val storeFile = tempDir.resolve("pending-work.json")
        val intentStore = DesktopWorkIntentStore(storeFile)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val online = AtomicBoolean(true)
        val monitor = object : DesktopConnectivityMonitor {
            override fun isConnected(): Boolean = online.get()
        }
        val runner = DesktopWorkRunner(
            parentScope = scope,
            offlinePollInterval = 1.hours,
            delayFn = {},
            connectivityMonitor = monitor,
            intentStore = intentStore,
        )
        try {
            intentStore.upsert(PersistedWorkIntent("k-ok", BackgroundWorkKind.Sync.name, "ok", true))
            runner.enqueue("k-ok", UniqueWorkPolicy.REPLACE, requiresNetwork = true) {}
            withTimeout(5_000) { runner.observe("k-ok").first { it == DesktopWorkState.Succeeded } }
            assertEquals(null, intentStore.get("k-ok"))

            intentStore.upsert(PersistedWorkIntent("k-fail", BackgroundWorkKind.Sync.name, "fail", true))
            runner.enqueue("k-fail", UniqueWorkPolicy.REPLACE, requiresNetwork = true) {
                throw S3Exception(kind = S3ErrorKind.InvalidConfig, message = "bad")
            }
            withTimeout(5_000) { runner.observe("k-fail").first { it is DesktopWorkState.Failed } }
            assertEquals(null, intentStore.get("k-fail"))

            intentStore.upsert(PersistedWorkIntent("k-vault", BackgroundWorkKind.Sync.name, "vault", true))
            runner.enqueue("k-vault", UniqueWorkPolicy.REPLACE, requiresNetwork = true) {
                throw SyncVaultChangedException()
            }
            withTimeout(5_000) {
                runner.observe("k-vault").first { it == DesktopWorkState.Cancelled(vaultChanged = true) }
            }
            assertEquals(null, intentStore.get("k-vault"))

            online.set(false)
            intentStore.upsert(PersistedWorkIntent("k-cancel", BackgroundWorkKind.Sync.name, "cancel", true))
            runner.enqueue("k-cancel", UniqueWorkPolicy.REPLACE, requiresNetwork = true) {}
            withTimeout(5_000) { runner.observe("k-cancel").first { it == DesktopWorkState.Queued } }
            runner.cancel("k-cancel")
            withTimeout(5_000) {
                while (intentStore.get("k-cancel") != null) {
                    delay(10)
                }
            }
            assertEquals(null, intentStore.get("k-cancel"))

            intentStore.upsert(PersistedWorkIntent("k-close", BackgroundWorkKind.Sync.name, "close", true))
            runner.enqueue("k-close", UniqueWorkPolicy.REPLACE, requiresNetwork = true) {}
            withTimeout(5_000) { runner.observe("k-close").first { it == DesktopWorkState.Queued } }
            runner.close()
            assertEquals("k-close", intentStore.get("k-close")?.key)
        } finally {
            runner.close()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }
}

package com.example.looma.desktop

import com.example.looma.core.localmodel.DesktopSystemMemoryMonitor
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.security.PosixOwnerOnlyFiles
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.core.work.UniqueWorkPolicy
import com.example.looma.feature.agent.domain.ConnectionStatus
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderPreset
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopSingleInstanceAndShutdownTest {
    @Test
    fun primaryAcquiresLockWritesActivationMetadataAndReleasesOnClose() {
        val baseDir = Files.createTempDirectory("looma-single-instance-lock").toFile()
        try {
            val first = DesktopSingleInstanceGuard.tryAcquireOrActivate(baseDir)
            assertTrue("Expected first instance to be Primary", first is SingleInstanceResult.Primary)
            val guard = (first as SingleInstanceResult.Primary).guard
            try {
                assertTrue("Expected lock file to exist", File(baseDir, DesktopSingleInstanceGuard.LOCK_FILE_NAME).isFile)
                val activationFile = File(baseDir, DesktopSingleInstanceGuard.ACTIVATION_FILE_NAME)
                assertTrue("Expected activation file to exist", activationFile.isFile)
                val endpoint = DesktopSingleInstanceGuard.readActivationEndpoint(activationFile)
                assertNotNull(endpoint)
                assertEquals(guard.port, endpoint!!.port)
                assertTrue(endpoint.token.length >= 32)
            } finally {
                guard.close()
                // Verify idempotent close
                guard.close()
            }

            assertFalse(
                "Expected activation file to be removed on close",
                File(baseDir, DesktopSingleInstanceGuard.ACTIVATION_FILE_NAME).exists(),
            )

            val reacquired = DesktopSingleInstanceGuard.tryAcquireOrActivate(baseDir)
            assertTrue("Expected new instance to acquire lock after close", reacquired is SingleInstanceResult.Primary)
            (reacquired as SingleInstanceResult.Primary).guard.close()
        } finally {
            baseDir.deleteRecursively()
        }
    }

    @Test
    fun primaryEnforcesOwnerOnlyPosixPermissionsOnBaseDirAndActivationFile() {
        val root = Files.createTempDirectory("looma-single-instance-perms").toFile()
        try {
            val baseDir = File(root, "Looma")
            val primary = (DesktopSingleInstanceGuard.tryAcquireOrActivate(baseDir) as SingleInstanceResult.Primary).guard
            try {
                val activationFile = File(baseDir, DesktopSingleInstanceGuard.ACTIVATION_FILE_NAME)
                assertTrue(activationFile.isFile)
                assertTrue(baseDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
                if (PosixOwnerOnlyFiles.isPosixFileSystem(baseDir.toPath())) {
                    assertEquals(
                        PosixFilePermissions.fromString("rwx------"),
                        Files.getPosixFilePermissions(baseDir.toPath()),
                    )
                    assertEquals(
                        PosixFilePermissions.fromString("rw-------"),
                        Files.getPosixFilePermissions(activationFile.toPath()),
                    )
                }
            } finally {
                primary.close()
            }

            if (PosixOwnerOnlyFiles.isPosixFileSystem(baseDir.toPath())) {
                Files.setPosixFilePermissions(
                    baseDir.toPath(),
                    PosixFilePermissions.fromString("rwxr-xr-x"),
                )
                val reacquired = (DesktopSingleInstanceGuard.tryAcquireOrActivate(baseDir) as SingleInstanceResult.Primary).guard
                try {
                    assertEquals(
                        PosixFilePermissions.fromString("rwx------"),
                        Files.getPosixFilePermissions(baseDir.toPath()),
                    )
                    val activationFile = File(baseDir, DesktopSingleInstanceGuard.ACTIVATION_FILE_NAME)
                    assertEquals(
                        PosixFilePermissions.fromString("rw-------"),
                        Files.getPosixFilePermissions(activationFile.toPath()),
                    )
                } finally {
                    reacquired.close()
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun duplicateLaunchSignalsPrimaryOverLoopbackWithoutOpeningStorage() {
        val baseDir = Files.createTempDirectory("looma-single-instance-ipc").toFile()
        try {
            val activatedLatch = CountDownLatch(1)
            val activationCount = AtomicInteger(0)
            val primaryResult = DesktopSingleInstanceGuard.tryAcquireOrActivate(
                baseDir = baseDir,
                onActivate = {
                    activationCount.incrementAndGet()
                    activatedLatch.countDown()
                },
            )
            assertTrue(primaryResult is SingleInstanceResult.Primary)
            val primary = (primaryResult as SingleInstanceResult.Primary).guard
            try {
                val secondaryResult = DesktopSingleInstanceGuard.tryAcquireOrActivate(baseDir)
                assertEquals(SingleInstanceResult.Secondary(activated = true), secondaryResult)
                assertTrue(
                    "Expected primary activation callback to be triggered",
                    activatedLatch.await(2, TimeUnit.SECONDS),
                )
                assertEquals(1, activationCount.get())
                assertFalse(
                    "Secondary launch must not create datastore directory",
                    File(baseDir, "datastore").exists(),
                )
                assertFalse(
                    "Secondary launch must not create databases directory",
                    File(baseDir, "databases").exists(),
                )
            } finally {
                primary.close()
            }
        } finally {
            baseDir.deleteRecursively()
        }
    }

    @Test
    fun pendingActivationIsDispatchedOnceCallbackIsRegistered() {
        val baseDir = Files.createTempDirectory("looma-single-instance-pending").toFile()
        try {
            val primary = (DesktopSingleInstanceGuard.tryAcquireOrActivate(baseDir) as SingleInstanceResult.Primary).guard
            try {
                val secondary = DesktopSingleInstanceGuard.tryAcquireOrActivate(baseDir)
                assertEquals(SingleInstanceResult.Secondary(activated = true), secondary)

                val latch = CountDownLatch(1)
                val activationCount = AtomicInteger(0)
                primary.setOnActivate {
                    activationCount.incrementAndGet()
                    latch.countDown()
                }
                assertTrue(
                    "Expected buffered activation to fire on callback registration",
                    latch.await(2, TimeUnit.SECONDS),
                )
                assertEquals(1, activationCount.get())
            } finally {
                primary.close()
            }
        } finally {
            baseDir.deleteRecursively()
        }
    }

    @Test
    fun invalidOrMissingTokenRequestsAreRejectedWithoutActivating() {
        val baseDir = Files.createTempDirectory("looma-single-instance-auth").toFile()
        try {
            val activationCount = AtomicInteger(0)
            val primary = (
                DesktopSingleInstanceGuard.tryAcquireOrActivate(
                    baseDir = baseDir,
                    socketTimeoutMs = 500,
                    onActivate = { activationCount.incrementAndGet() },
                ) as SingleInstanceResult.Primary
                ).guard
            try {
                val invalidPayloads = listOf(
                    "ACTIVATE\n",
                    "ACTIVATE \n",
                    "ACTIVATE wrong-token\n",
                    "PING ${primary.endpoint.token}\n",
                    "\n",
                )
                for (payload in invalidPayloads) {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), primary.port), 500)
                        socket.soTimeout = 500
                        socket.getOutputStream().write(payload.toByteArray(StandardCharsets.UTF_8))
                        socket.getOutputStream().flush()
                        val response = socket.getInputStream().bufferedReader(StandardCharsets.UTF_8).readLine()
                        assertEquals("Expected ERR for payload: $payload", "ERR", response)
                    }
                }
                // Also test immediate EOF without sending bytes
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), primary.port), 500)
                }

                // Confirm valid request still works afterwards and only increments once
                val validLatch = CountDownLatch(1)
                primary.setOnActivate {
                    activationCount.incrementAndGet()
                    validLatch.countDown()
                }
                assertTrue(
                    DesktopSingleInstanceGuard.sendActivateRequest(
                        port = primary.port,
                        token = primary.endpoint.token,
                        socketTimeoutMs = 500,
                    ),
                )
                assertTrue(validLatch.await(2, TimeUnit.SECONDS))
                assertEquals(1, activationCount.get())
            } finally {
                primary.close()
            }
        } finally {
            baseDir.deleteRecursively()
        }
    }

    @Test
    fun primaryRecoversFromStaleActivationFile() {
        val baseDir = Files.createTempDirectory("looma-single-instance-stale").toFile()
        try {
            val activationFile = File(baseDir, DesktopSingleInstanceGuard.ACTIVATION_FILE_NAME)
            activationFile.writeText("port=1\ntoken=stale-dead-token\n", StandardCharsets.UTF_8)

            val activatedLatch = CountDownLatch(1)
            val primaryResult = DesktopSingleInstanceGuard.tryAcquireOrActivate(
                baseDir = baseDir,
                onActivate = { activatedLatch.countDown() },
            )
            assertTrue(primaryResult is SingleInstanceResult.Primary)
            val primary = (primaryResult as SingleInstanceResult.Primary).guard
            try {
                val updated = DesktopSingleInstanceGuard.readActivationEndpoint(activationFile)
                assertNotNull(updated)
                assertEquals(primary.port, updated!!.port)
                assertTrue(updated.token != "stale-dead-token")

                val secondaryResult = DesktopSingleInstanceGuard.tryAcquireOrActivate(baseDir)
                assertEquals(SingleInstanceResult.Secondary(activated = true), secondaryResult)
                assertTrue(activatedLatch.await(2, TimeUnit.SECONDS))
            } finally {
                primary.close()
            }
        } finally {
            baseDir.deleteRecursively()
        }
    }

    @Test
    fun shutdownCoordinatorCancelsAppScopeBeforeClosingAppAndIsIdempotent() {
        val events = mutableListOf<String>()
        val coordinator = DesktopShutdownCoordinator(
            cancelAppScope = { events.add("cancelAppScope") },
            closeDesktopApp = { events.add("closeDesktopApp") },
            closeSingleInstance = { events.add("closeSingleInstance") },
            exitApplication = { events.add("exitApplication") },
        )

        coordinator.quit()
        coordinator.quit()
        coordinator.quit()

        assertEquals(
            listOf(
                "cancelAppScope",
                "closeDesktopApp",
                "closeSingleInstance",
                "exitApplication",
            ),
            events,
        )
    }

    @Test
    fun shutdownCoordinatorDrainsInFlightAppScopeAndWorkBeforeClosingDesktopApp() {
        val events = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val workRunner = DesktopWorkRunner(parentScope = scope)
        val scopeJobStarted = CountDownLatch(1)
        val workerJobStarted = CountDownLatch(1)
        val cleanupFinished = AtomicBoolean(false)
        val workerCleanupFinished = AtomicBoolean(false)

        scope.launch {
            try {
                scopeJobStarted.countDown()
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    delay(80L)
                    cleanupFinished.set(true)
                    events.add("scopeJobCleanedUp")
                }
            }
        }
        workRunner.enqueue(key = "drain-test", policy = UniqueWorkPolicy.REPLACE) {
            try {
                workerJobStarted.countDown()
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    delay(80L)
                    workerCleanupFinished.set(true)
                    events.add("workerJobCleanedUp")
                }
            }
        }

        assertTrue(scopeJobStarted.await(2, TimeUnit.SECONDS))
        assertTrue(workerJobStarted.await(2, TimeUnit.SECONDS))

        val coordinator = DesktopShutdownCoordinator(
            cancelAppScope = {
                events.add("cancelAppScope")
                scope.cancel()
            },
            awaitAppScope = { scope.coroutineContext[Job]?.join() },
            closeDesktopApp = {
                assertTrue(cleanupFinished.get())
                assertTrue(workerCleanupFinished.get())
                events.add("closeDesktopApp")
                workRunner.close()
            },
            closeSingleInstance = { events.add("closeSingleInstance") },
            exitApplication = { events.add("exitApplication") },
            appScopeDrainTimeoutMs = 2_000L,
        )

        coordinator.quit()

        assertEquals("cancelAppScope", events.first())
        val closeIndex = events.indexOf("closeDesktopApp")
        assertTrue(events.indexOf("scopeJobCleanedUp") in 1 until closeIndex)
        assertTrue(events.indexOf("workerJobCleanedUp") in 1 until closeIndex)
        assertEquals(
            listOf("closeDesktopApp", "closeSingleInstance", "exitApplication"),
            events.subList(closeIndex, events.size),
        )
    }

    @Test
    fun shutdownCoordinatorProceedsAfterDrainTimeoutWhenCoroutineIgnoresCancellation() {
        val events = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val jobStarted = CountDownLatch(1)
        val releaseStalledJob = CountDownLatch(1)

        scope.launch {
            try {
                jobStarted.countDown()
                try {
                    awaitCancellation()
                } catch (cancel: CancellationException) {
                    releaseStalledJob.await(5, TimeUnit.SECONDS)
                    throw cancel
                }
            } finally {
                events.add("stalledJobFinished")
            }
        }

        assertTrue(jobStarted.await(2, TimeUnit.SECONDS))

        val startNanos = System.nanoTime()
        try {
            val coordinator = DesktopShutdownCoordinator(
                cancelAppScope = {
                    events.add("cancelAppScope")
                    scope.cancel()
                },
                awaitAppScope = { scope.coroutineContext[Job]?.join() },
                closeDesktopApp = { events.add("closeDesktopApp") },
                closeSingleInstance = { events.add("closeSingleInstance") },
                exitApplication = { events.add("exitApplication") },
                appScopeDrainTimeoutMs = 150L,
            )

            coordinator.quit()
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)

            assertTrue("Expected bounded drain timeout to return promptly, took ${elapsedMs}ms", elapsedMs < 2_000L)
            assertEquals(
                listOf(
                    "cancelAppScope",
                    "closeDesktopApp",
                    "closeSingleInstance",
                    "exitApplication",
                ),
                events.take(4),
            )
        } finally {
            releaseStalledJob.countDown()
            scope.cancel()
        }
    }

    @Test
    fun desktopPlatformBindingsCloseDisposesSystemMemoryMonitorSafely() {
        val baseDir = Files.createTempDirectory("looma-bindings-memory-close").toFile()
        try {
            val closeCalls = AtomicInteger(0)
            val spyMonitor = object : SystemMemoryMonitor {
                override fun totalRamBytes(): Long = 8L * 1024L * 1024L * 1024L
                override fun isLowMemoryDevice(): Boolean = false
                override fun registerPressureListener(listener: () -> Unit): AutoCloseable = AutoCloseable {}
                override fun close() {
                    closeCalls.incrementAndGet()
                }
            }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val bindings = DesktopPlatformBindings(
                appScope = scope,
                appPaths = AppPaths(baseDir = baseDir),
                systemMemoryMonitor = spyMonitor,
            )
            try {
                scope.cancel()
                bindings.close()
                bindings.close()
                assertEquals(2, closeCalls.get())
            } finally {
                scope.cancel()
            }

            // Also verify real DesktopSystemMemoryMonitor removes listeners and is idempotent on close()
            val realMonitor = DesktopSystemMemoryMonitor(enableNativeWatcher = false)
            val pressureCalls = AtomicInteger(0)
            realMonitor.registerPressureListener { pressureCalls.incrementAndGet() }
            realMonitor.notifyMemoryPressure()
            assertEquals(1, pressureCalls.get())

            val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val bindings2 = DesktopPlatformBindings(
                appScope = scope2,
                appPaths = AppPaths(baseDir = File(baseDir, "second")),
                systemMemoryMonitor = realMonitor,
            )
            try {
                scope2.cancel()
                bindings2.close()
                bindings2.close()
                realMonitor.notifyMemoryPressure()
                assertEquals("Closed monitor must not notify listeners", 1, pressureCalls.get())
            } finally {
                scope2.cancel()
            }
        } finally {
            baseDir.deleteRecursively()
        }
    }

    @Test
    fun agentProviderRepositoryUsesAppScopeAndCancelsInFlightWorkOnAppScopeCancel() = runBlocking {
        val baseDir = Files.createTempDirectory("looma-agent-provider-scope").toFile()
        val vaultDir = Files.createTempDirectory("looma-agent-provider-vault").toFile()
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val requestAccepted = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)
        val acceptThread = Thread {
            runCatching {
                server.accept().use { socket ->
                    requestAccepted.countDown()
                    releaseServer.await(5, TimeUnit.SECONDS)
                    socket.close()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = appScope,
            appPaths = AppPaths(baseDir = baseDir),
        )
        try {
            val repo = desktopApp.graph.agentProviderRepository
            assertNotNull("Expected Desktop LoomaGraph to provide AgentProviderRepository", repo)
            repo!!

            withTimeout(5_000L) {
                repo.loaded.first { it }
            }

            val connection = ProviderConnection(
                id = "hanging-local",
                name = "Hanging Local",
                preset = ProviderPreset.CUSTOM,
                baseUrl = "http://127.0.0.1:${server.localPort}/v1",
                apiKey = "test-key",
            )
            repo.saveConnection(connection)
            repo.testConnection(connection.id)

            assertTrue(
                "Expected in-flight testConnection HTTP request to reach local server",
                requestAccepted.await(5, TimeUnit.SECONDS),
            )
            assertEquals(ConnectionStatus.CHECKING, repo.connectionById(connection.id)?.status)

            val appJob = appScope.coroutineContext[Job]!!
            appScope.cancel()

            // Wait for cancellation to propagate to all child jobs of appScope
            withTimeout(5_000L) {
                appJob.join()
            }
            assertTrue("Expected appScope Job to be cancelled", appJob.isCancelled)
            assertFalse("Expected appScope Job to no longer be active", appJob.isActive)

            // Unblock the server socket and give any leaked scope a chance to mutate state
            releaseServer.countDown()
            delay(150L)
            assertEquals(
                "Cancelled testConnection job must not complete after appScope cancellation",
                ConnectionStatus.CHECKING,
                repo.connectionById(connection.id)?.status,
            )
        } finally {
            releaseServer.countDown()
            runCatching { server.close() }
            runCatching { acceptThread.join(1_000L) }
            runCatching { appScope.cancel() }
            runCatching { desktopApp.close() }
            baseDir.deleteRecursively()
            vaultDir.deleteRecursively()
        }
    }
}

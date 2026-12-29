package com.example.looma.desktop

import com.example.looma.LoomaGraph
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.model.NotePath
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.core.work.BackgroundWorkKind
import com.example.looma.core.work.DesktopConnectivityMonitor
import com.example.looma.core.work.DesktopWorkIntentStore
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.core.work.DesktopWorkState
import com.example.looma.core.work.PersistedWorkIntent
import com.example.looma.feature.search.data.semantic.DesktopSemanticWorkPort
import com.example.looma.feature.search.data.semantic.PassageVectorStore
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import com.example.looma.feature.sync.data.DesktopSyncWorkPort
import com.example.looma.feature.sync.domain.S3SyncConfig
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DesktopWorkRecoveryTest {

    private fun startMockS3Server(requestCount: AtomicInteger): HttpServer {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
                <Name>test-bucket</Name>
                <IsTruncated>false</IsTruncated>
            </ListBucketResult>
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requestCount.incrementAndGet()
            exchange.requestBody.use { it.readBytes() }
            exchange.responseHeaders.add("Content-Type", "application/xml")
            exchange.sendResponseHeaders(200, xml.size.toLong())
            exchange.responseBody.use { it.write(xml) }
        }
        server.start()
        return server
    }

    @Test
    fun restoresPersistedSyncIntentAcrossRestartAndRunsToCompletionWhenOnline() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-sync-recovery-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val requestCount = AtomicInteger(0)
        val server = startMockS3Server(requestCount)
        try {
            val endpoint = "http://127.0.0.1:${server.address.port}"
            val syncConfig = S3SyncConfig(
                endpoint = endpoint,
                region = "us-east-1",
                bucket = "test-bucket",
                accessKey = "access-key",
                secretKey = "secret-key",
                remotePrefix = "notes",
                pathStyle = true,
            )

            val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val offlineMonitor = object : DesktopConnectivityMonitor {
                override fun isConnected(): Boolean = false
            }
            val storage1 = VaultStorageAccess()
            val provider1 = DesktopVaultProvider(
                initialDirectory = vaultDir,
                appPaths = appPaths,
                storage = storage1,
                scope = scope1,
            )
            val intentStore1 = DesktopWorkIntentStore(appPaths)
            val runner1 = DesktopWorkRunner(
                parentScope = scope1,
                offlinePollInterval = 1.hours,
                connectivityMonitor = offlineMonitor,
                intentStore = intentStore1,
            )
            val bindings1 = DesktopPlatformBindings(
                appScope = scope1,
                appPaths = appPaths,
                vaultStorage = storage1,
                vaultProvider = provider1,
                workIntentStore = intentStore1,
                connectivityMonitor = offlineMonitor,
                workRunner = runner1,
                httpClient = createLoomaHttpClient(),
            )
            val graph1 = LoomaGraph.create(bindings1)
            try {
                graph1.syncRepository!!.saveConfig(syncConfig)
                graph1.syncRepository!!.enqueueSync()
                assertEquals(1, intentStore1.loadAll().size)
                assertEquals(0, requestCount.get())
            } finally {
                graph1.close()
                scope1.coroutineContext[Job]?.cancelAndJoin()
            }

            assertEquals(1, DesktopWorkIntentStore(appPaths).loadAll().size)

            val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val online = AtomicBoolean(true)
            val changes = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
            val onlineMonitor = object : DesktopConnectivityMonitor {
                override fun isConnected(): Boolean = online.get()
                override val connectivityChanges: Flow<Boolean> = changes
            }
            val storage2 = VaultStorageAccess()
            val provider2 = DesktopVaultProvider(
                initialDirectory = vaultDir,
                appPaths = appPaths,
                storage = storage2,
                scope = scope2,
            )
            val intentStore2 = DesktopWorkIntentStore(appPaths)
            val runner2 = DesktopWorkRunner(
                parentScope = scope2,
                offlinePollInterval = 1.hours,
                connectivityMonitor = onlineMonitor,
                intentStore = intentStore2,
            )
            val bindings2 = DesktopPlatformBindings(
                appScope = scope2,
                appPaths = appPaths,
                vaultStorage = storage2,
                vaultProvider = provider2,
                workIntentStore = intentStore2,
                connectivityMonitor = onlineMonitor,
                workRunner = runner2,
                httpClient = createLoomaHttpClient(),
            )
            val graph2 = LoomaGraph.create(bindings2)
            try {
                val restoreJob = bindings2.restorePendingWork(graph2)
                withTimeout(15_000L) { restoreJob.join() }
                val vault = provider2.requireCurrentVault()
                val workKey = "vault-sync-${vault.id.value}"
                val stateFlow = runner2.observe(workKey)
                val terminalState = try {
                    withTimeout(15_000L) {
                        stateFlow.first {
                            it == DesktopWorkState.Succeeded ||
                                it is DesktopWorkState.Failed ||
                                it is DesktopWorkState.Cancelled
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    fail(
                        "Timed out waiting for restored sync work '$workKey' to complete: " +
                            "state=${stateFlow.value}, requests=${requestCount.get()}, " +
                            "pendingIntents=${intentStore2.loadAll()}",
                    )
                    throw e
                }
                when (terminalState) {
                    DesktopWorkState.Succeeded -> Unit
                    is DesktopWorkState.Failed -> fail(
                        "Restored sync work failed: ${terminalState.error?.stackTraceToString() ?: "unknown error"}",
                    )
                    is DesktopWorkState.Cancelled -> fail(
                        "Restored sync work was cancelled (vaultChanged=${terminalState.vaultChanged})",
                    )
                    else -> fail("Unexpected terminal state: $terminalState")
                }
                assertTrue(requestCount.get() > 0)
                assertTrue(intentStore2.loadAll().isEmpty())
            } finally {
                graph2.close()
                scope2.coroutineContext[Job]?.cancelAndJoin()
            }
        } finally {
            server.stop(0)
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun startupRestorationDropsStaleVaultAndInvalidSyncConfigIntents() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-stale-recovery-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val storage = VaultStorageAccess()
        val provider = DesktopVaultProvider(
            initialDirectory = vaultDir,
            appPaths = appPaths,
            storage = storage,
            scope = scope,
        )
        val activeVault = provider.requireCurrentVault()
        val intentStore = DesktopWorkIntentStore(appPaths)
        intentStore.upsert(
            PersistedWorkIntent(
                key = "vault-sync-wrong-vault",
                kind = BackgroundWorkKind.Sync.name,
                title = "Wrong Vault",
                requiresNetwork = true,
                payload = mapOf(
                    DesktopSyncWorkPort.PAYLOAD_VAULT_ID to "other-id",
                    DesktopSyncWorkPort.PAYLOAD_VAULT_ROOT_PATH to "/nonexistent/path",
                ),
            ),
        )
        intentStore.upsert(
            PersistedWorkIntent(
                key = "vault-sync-${activeVault.id.value}",
                kind = BackgroundWorkKind.Sync.name,
                title = activeVault.name,
                requiresNetwork = true,
                payload = mapOf(
                    DesktopSyncWorkPort.PAYLOAD_VAULT_ID to activeVault.id.value,
                    DesktopSyncWorkPort.PAYLOAD_VAULT_ROOT_PATH to activeVault.rootPath,
                ),
            ),
        )
        intentStore.upsert(
            PersistedWorkIntent(
                key = DesktopSemanticWorkPort.MODEL_WORK_NAME,
                kind = BackgroundWorkKind.SemanticModelDownload.name,
                title = DesktopSemanticWorkPort.MODEL_WORK_NAME,
                requiresNetwork = true,
            ),
        )

        val bindings = DesktopPlatformBindings(
            appScope = scope,
            appPaths = appPaths,
            vaultStorage = storage,
            vaultProvider = provider,
            workIntentStore = intentStore,
        )
        val graph = LoomaGraph.create(bindings)
        try {
            val restoreJob = bindings.restorePendingWork(graph)
            withTimeout(5_000) { restoreJob.join() }
            assertTrue(intentStore.loadAll().isEmpty())
        } finally {
            graph.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun startupSemanticResumeTransitionsPartialToReadyWhenDirtyRowsExist() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-sem-recovery-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        File(vaultDir, "dirty.md").writeText("# Dirty Note\n\nNeeds re-indexing on startup.", Charsets.UTF_8)
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val storage = VaultStorageAccess()
        val provider = DesktopVaultProvider(
            initialDirectory = vaultDir,
            appPaths = appPaths,
            storage = storage,
            scope = scope,
        )
        val vault = provider.requireCurrentVault()
        val fakeEmbedder = object : EmbeddingRuntime {
            override val dimensions: Int = 4
            override suspend fun document(text: String, title: String): FloatArray = floatArrayOf(1f, 0f, 0f, 0f)
            override suspend fun query(text: String): FloatArray = floatArrayOf(1f, 0f, 0f, 0f)
            override fun close() {}
        }
        val bindings = DesktopPlatformBindings(
            appScope = scope,
            appPaths = appPaths,
            vaultStorage = storage,
            vaultProvider = provider,
            localEmbeddingDelegate = fakeEmbedder,
        )
        val graph = LoomaGraph.create(bindings)
        try {
            val semantic = graph.semanticSearch!!
            val dbFile = semantic.store.databaseFile
            PassageVectorStore(dbFile).use { store ->
                store.complete(vault.id)
                store.markInitialized(vault.id)
                store.enable(vault.id)
                store.mark(vault.id, listOf(NotePath("dirty.md")))
            }
            semantic.enqueuePendingUpdates(vault)
            val ready = withTimeout(5_000) {
                semantic.indexState.first { it == SemanticWorkState.Ready }
            }
            assertEquals(SemanticWorkState.Ready, ready)
            assertFalse(semantic.store.hasPending(vault.id))
        } finally {
            graph.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }
}

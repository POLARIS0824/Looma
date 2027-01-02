package com.example.looma.core.work

import com.example.looma.core.localmodel.DesktopModelDownloadWorkPort
import com.example.looma.core.localmodel.ModelDownloadWorkState
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.LinkHint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteIndexPort
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.search.data.semantic.DesktopSemanticWorkPort
import com.example.looma.feature.search.data.semantic.PassageVectorStore
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import com.example.looma.feature.sync.data.DesktopSyncWorkPort
import com.example.looma.feature.sync.data.SyncActiveWork
import com.example.looma.feature.sync.data.SyncDatabase
import com.example.looma.feature.sync.data.SyncEntryEntity
import com.example.looma.feature.sync.data.SyncPreferences
import com.example.looma.feature.sync.data.SyncRepository
import com.example.looma.feature.sync.data.SyncStateDao
import com.example.looma.feature.sync.data.SyncVaultStateEntity
import com.example.looma.feature.sync.domain.S3SyncConfig
import com.example.looma.feature.sync.domain.SyncPhase
import com.example.looma.feature.sync.domain.SyncRunOutcome
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopWorkPortsTest {

    @Test
    fun desktopSyncWorkPortStartsReportsThrottledProgressAndCancels() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val timeSource = TestTimeSource()
        val vault = Vault(VaultId("v1"), "/tmp/notes")
        val release = CompletableDeferred<Unit>()
        val syncedObserved = CompletableDeferred<Unit>()
        try {
            val port = DesktopSyncWorkPort(
                runner = runner,
                runSync = { _, onProgress ->
                    onProgress(SyncPhase.SCANNING_LOCAL, 0, 0)
                    onProgress(SyncPhase.SYNCING, 1, 10)
                    timeSource += 100.milliseconds
                    onProgress(SyncPhase.SYNCING, 2, 10)
                    syncedObserved.complete(Unit)
                    release.await()
                    onProgress(SyncPhase.SYNCING, 10, 10)
                },
                timeSource = timeSource,
            )

            port.enqueueSync(vault)
            withTimeout(5_000) { syncedObserved.await() }
            val running = withTimeout(5_000) {
                port.observeWork(vault).first { it is SyncActiveWork.Running }
            } as SyncActiveWork.Running
            assertEquals(SyncPhase.SYNCING, running.phase)
            assertEquals(1, running.completed)
            assertEquals(10, running.total)

            port.cancelSync(vault)
            val afterCancel = withTimeout(5_000) {
                port.observeWork(vault).first { it == null }
            }
            assertNull(afterCancel)
        } finally {
            release.complete(Unit)
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun desktopModelDownloadWorkPortStartsMonitorsAndCancels() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val started = CompletableDeferred<Unit>()
        try {
            val port = DesktopModelDownloadWorkPort(
                runner = runner,
                runDownload = { _, onProgress ->
                    onProgress(42)
                    started.complete(Unit)
                    awaitCancellation()
                },
            )

            port.enqueueDownload("gemma-4")
            withTimeout(5_000) { started.await() }
            val running = withTimeout(5_000) {
                port.observeDownload("gemma-4").first { it == ModelDownloadWorkState.Running(42) }
            }
            assertEquals(ModelDownloadWorkState.Running(42), running)

            port.cancelDownload("gemma-4")
            val cancelled = withTimeout(5_000) {
                port.observeDownload("gemma-4").first { it == ModelDownloadWorkState.Cancelled }
            }
            assertEquals(ModelDownloadWorkState.Cancelled, cancelled)
        } finally {
            runner.close()
            scope.cancel()
        }
    }

    @Test
    fun desktopSemanticWorkPortSupportsIndexIncrementalAppendAndCancel() = runBlocking {
        val tempDir = Files.createTempDirectory("looma-desktop-semantic-port-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val store = PassageVectorStore(File(tempDir, "passages.db"))
        val vault = Vault(VaultId("v-sem"), tempDir.absolutePath)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val firstIndexStarted = CompletableDeferred<Unit>()
        val releaseFirstIndex = CompletableDeferred<Unit>()
        val runs = CopyOnWriteArrayList<Boolean>()
        try {
            val port = DesktopSemanticWorkPort(
                runner = runner,
                currentVault = vaultFlow,
                requireCurrentVault = { vault },
                store = store,
                modelIsReady = { true },
                downloadModel = {},
                rebuildIndex = { _, incremental, onProgress ->
                    runs.add(incremental)
                    onProgress(1, 2)
                    if (!incremental) {
                        firstIndexStarted.complete(Unit)
                        releaseFirstIndex.await()
                    }
                    onProgress(2, 2)
                    store.complete(vault.id)
                    store.markInitialized(vault.id)
                },
            )

            port.enqueueIndex()
            withTimeout(5_000) { firstIndexStarted.await() }

            port.enqueueUpdates(vault)
            port.enqueueUpdates(vault)

            releaseFirstIndex.complete(Unit)
            val ready = withTimeout(5_000) {
                port.indexState.first { it == SemanticWorkState.Ready }
            }
            assertEquals(SemanticWorkState.Ready, ready)
            assertEquals(listOf(false, true), runs.toList())

            port.cancelIndex()
            assertFalse(store.enabled(vault.id))
            val cancelled = withTimeout(5_000) {
                port.indexState.first { it == SemanticWorkState.Cancelled }
            }
            assertEquals(SemanticWorkState.Cancelled, cancelled)
            assertTrue(port.supported)
        } finally {
            releaseFirstIndex.complete(Unit)
            runner.close()
            store.close()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun desktopSemanticWorkPortUsesEndpointReadinessAndReactsToStoreSwitch() = runBlocking {
        val tempDir = Files.createTempDirectory("looma-desktop-semantic-endpoint-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val storeA = PassageVectorStore(File(tempDir, "passages-a.db"))
        val storeB = PassageVectorStore(File(tempDir, "passages-b.db"))
        var activeStore = storeA
        var configured = false
        val vault = Vault(VaultId("v-ep"), tempDir.absolutePath)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        try {
            val port = DesktopSemanticWorkPort(
                runner = runner,
                currentVault = vaultFlow,
                requireCurrentVault = { vault },
                storeProvider = { activeStore },
                modelIsReady = { configured },
                downloadModel = null,
                rebuildIndex = { _, _, _ -> },
            )

            assertEquals(SemanticWorkState.Idle, withTimeout(5_000) { port.modelState.first() })
            port.enqueueDownload()
            assertEquals(SemanticWorkState.Idle, withTimeout(5_000) { port.modelState.first() })
            var threwMissing = false
            try {
                port.enqueueIndex()
            } catch (_: com.example.looma.feature.search.data.semantic.SemanticModelMissingException) {
                threwMissing = true
            }
            assertTrue(threwMissing)

            configured = true
            storeA.complete(vault.id)
            storeA.markInitialized(vault.id)
            port.notifyModelChanged()
            assertEquals(
                SemanticWorkState.Ready,
                withTimeout(5_000) { port.modelState.first { it == SemanticWorkState.Ready } },
            )
            assertEquals(
                SemanticWorkState.Ready,
                withTimeout(5_000) { port.indexState.first { it == SemanticWorkState.Ready } },
            )

            activeStore = storeB
            port.notifyModelChanged()
            assertEquals(
                SemanticWorkState.Idle,
                withTimeout(5_000) { port.indexState.first { it == SemanticWorkState.Idle } },
            )
            assertFalse(withTimeout(5_000) { port.hasIndex.first { !it } })
        } finally {
            runner.close()
            storeA.close()
            storeB.close()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun desktopSyncWorkPortPersistsAcrossCloseAndClearsOnCompleteAndCancel() = runBlocking {
        val tempDir = Files.createTempDirectory("looma-sync-port-persist-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val intentStore = DesktopWorkIntentStore(File(tempDir, "pending-work.json"))
        val online = java.util.concurrent.atomic.AtomicBoolean(false)
        val changes = kotlinx.coroutines.flow.MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
        val monitor = object : DesktopConnectivityMonitor {
            override fun isConnected(): Boolean = online.get()
            override val connectivityChanges: kotlinx.coroutines.flow.Flow<Boolean> = changes
        }
        val runner1 = DesktopWorkRunner(
            parentScope = scope,
            offlinePollInterval = 3_600_000.milliseconds,
            connectivityMonitor = monitor,
            intentStore = intentStore,
        )
        val vault = Vault(VaultId("v-sync-persist"), tempDir.absolutePath)
        try {
            val port1 = DesktopSyncWorkPort(
                runner = runner1,
                runSync = { _, _ -> },
                intentStore = intentStore,
            )
            port1.enqueueSync(vault)
            withTimeout(5_000) {
                port1.observeWork(vault).first { it == SyncActiveWork.Queued }
            }
            assertEquals(1, intentStore.loadAll().size)

            runner1.close()
            assertEquals(1, intentStore.loadAll().size)

            val completed = CompletableDeferred<Unit>()
            val runner2 = DesktopWorkRunner(
                parentScope = scope,
                offlinePollInterval = 3_600_000.milliseconds,
                connectivityMonitor = monitor,
                intentStore = intentStore,
            )
            try {
                val port2 = DesktopSyncWorkPort(
                    runner = runner2,
                    runSync = { _, _ -> completed.complete(Unit) },
                    intentStore = intentStore,
                )
                port2.enqueueSync(vault)
                online.set(true)
                changes.emit(true)
                withTimeout(5_000) { completed.await() }
                withTimeout(5_000) {
                    port2.observeWork(vault).first { it == null }
                }
                assertTrue(intentStore.loadAll().isEmpty())

                online.set(false)
                port2.enqueueSync(vault)
                assertEquals(1, intentStore.loadAll().size)
                port2.cancelSync(vault)
                assertTrue(intentStore.loadAll().isEmpty())
            } finally {
                runner2.close()
            }
        } finally {
            runner1.close()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun desktopSemanticWorkPortPersistsIntentsAndClearsOnCancelAndCompletion() = runBlocking {
        val tempDir = Files.createTempDirectory("looma-semantic-port-persist-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val intentStore = DesktopWorkIntentStore(File(tempDir, "pending-work.json"))
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {}, intentStore = intentStore)
        val store = PassageVectorStore(File(tempDir, "passages.db"))
        val vault = Vault(VaultId("v-sem-persist"), tempDir.absolutePath)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        try {
            val port = DesktopSemanticWorkPort(
                runner = runner,
                currentVault = vaultFlow,
                requireCurrentVault = { vault },
                store = store,
                modelIsReady = { true },
                downloadModel = null,
                rebuildIndex = { _, _, _ ->
                    started.complete(Unit)
                    release.await()
                    store.complete(vault.id)
                    store.markInitialized(vault.id)
                },
                intentStore = intentStore,
            )

            port.enqueueIndex()
            withTimeout(5_000) { started.await() }
            assertEquals("false", intentStore.get("semantic-index-v-sem-persist")?.payload?.get("incremental"))

            port.enqueueUpdates(vault)
            assertEquals("false", intentStore.get("semantic-index-v-sem-persist")?.payload?.get("incremental"))

            port.cancelIndex(vault.id)
            assertTrue(intentStore.loadAll().isEmpty())

            store.enable(vault.id)
            release.complete(Unit)
            port.enqueueUpdates(vault)
            withTimeout(5_000) {
                port.indexState.first { it == SemanticWorkState.Ready }
            }
            assertTrue(intentStore.loadAll().isEmpty())
        } finally {
            release.complete(Unit)
            runner.close()
            store.close()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun desktopSyncWorkPortRecordsTerminalFailureOnceInSyncDatabaseAfterRetriesExhaust() = runBlocking {
        val tempDir = Files.createTempDirectory("looma-sync-terminal-fail-").toFile()
        val vaultDir = File(tempDir, "vault").apply { mkdirs() }
        val appDataDir = File(tempDir, "appdata").apply { mkdirs() }
        val appPaths = AppPaths(appDataDir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = Vault(VaultId("v-terminal-fail"), vaultDir.absolutePath)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val vaults = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vault
        }
        val noteIndex = object : NoteIndexPort {
            override suspend fun apply(change: NoteChange) = Unit
            override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
        }
        val notes = NoteStore(vaults = vaults, index = noteIndex)
        val db = SyncDatabase.build(appPaths)
        val realDao = db.syncStateDao()
        val recordedStates = CopyOnWriteArrayList<SyncVaultStateEntity>()
        val recordingDao = object : SyncStateDao {
            override suspend fun entriesFor(vaultId: String, targetKey: String): List<SyncEntryEntity> =
                realDao.entriesFor(vaultId, targetKey)

            override suspend fun upsertEntry(entry: SyncEntryEntity) = realDao.upsertEntry(entry)

            override suspend fun upsertEntries(entries: List<SyncEntryEntity>) = realDao.upsertEntries(entries)

            override suspend fun deleteEntry(vaultId: String, targetKey: String, path: String) =
                realDao.deleteEntry(vaultId, targetKey, path)

            override suspend fun deleteEntries(vaultId: String, targetKey: String, paths: List<String>) =
                realDao.deleteEntries(vaultId, targetKey, paths)

            override fun observeVaultState(vaultId: String, targetKey: String): Flow<SyncVaultStateEntity?> =
                realDao.observeVaultState(vaultId, targetKey)

            override suspend fun getVaultState(vaultId: String, targetKey: String): SyncVaultStateEntity? =
                realDao.getVaultState(vaultId, targetKey)

            override suspend fun upsertVaultState(state: SyncVaultStateEntity) {
                recordedStates.add(state)
                realDao.upsertVaultState(state)
            }
        }
        val httpClient = HttpClient(MockEngine { throw IOException("s3 endpoint unreachable") })
        val s3Client = S3Client(httpClient).apply { retrySleeper = {} }
        val monitor = object : DesktopConnectivityMonitor {
            override fun isConnected(): Boolean = true
        }
        val runner = DesktopWorkRunner(
            parentScope = scope,
            maxRetries = 2,
            delayFn = {},
            connectivityMonitor = monitor,
        )
        val preferences = SyncPreferences(appPaths)
        val attempts = AtomicInteger(0)
        try {
            lateinit var repository: SyncRepository
            val port = DesktopSyncWorkPort(
                runner = runner,
                runSync = { target, onProgress ->
                    attempts.incrementAndGet()
                    repository.runSync(
                        target = target,
                        onProgress = onProgress,
                        recordFailureOnException = false,
                    )
                },
                onTerminalFailure = { target, error ->
                    repository.recordSyncFailure(target, error)
                },
            )
            repository = SyncRepository(
                work = port,
                vaults = vaults,
                preferences = preferences,
                notes = notes,
                syncStateDao = recordingDao,
                s3Client = s3Client,
            )
            val config = S3SyncConfig(
                endpoint = "https://example.invalid",
                region = "auto",
                bucket = "vault-bucket",
                accessKey = "test-access",
                secretKey = "test-secret",
                remotePrefix = "notes/",
                pathStyle = true,
            )
            repository.saveConfig(config)

            repository.enqueueSync()
            withTimeout(5_000) {
                runner.observe("vault-sync-${vault.id.value}").first { it is DesktopWorkState.Failed }
            }

            assertEquals(3, attempts.get())
            assertEquals(1, recordedStates.size)
            assertEquals(SyncRunOutcome.FAILED.name, recordedStates.single().lastOutcome)
            val stored = realDao.getVaultState(vault.id.value, recordedStates.single().targetKey)
            assertEquals(SyncRunOutcome.FAILED.name, stored?.lastOutcome)
            assertEquals(1, stored?.lastFailed)
        } finally {
            runner.close()
            httpClient.close()
            db.close()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }
}

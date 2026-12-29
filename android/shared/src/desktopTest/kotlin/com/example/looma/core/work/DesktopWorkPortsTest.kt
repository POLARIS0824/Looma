package com.example.looma.core.work

import com.example.looma.core.localmodel.DesktopModelDownloadWorkPort
import com.example.looma.core.localmodel.ModelDownloadWorkState
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.feature.search.data.semantic.DesktopSemanticWorkPort
import com.example.looma.feature.search.data.semantic.PassageVectorStore
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import com.example.looma.feature.sync.data.DesktopSyncWorkPort
import com.example.looma.feature.sync.data.SyncActiveWork
import com.example.looma.feature.sync.domain.SyncPhase
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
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
}

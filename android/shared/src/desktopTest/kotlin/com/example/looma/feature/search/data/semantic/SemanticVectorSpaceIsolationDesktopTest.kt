package com.example.looma.feature.search.data.semantic

import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.work.DesktopWorkRunner
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticVectorSpaceIsolationDesktopTest {
    @Test
    fun vectorSpaceKeyProducesFilesystemSafeCollisionFreeIdentifiers() {
        val trickyA = VectorSpaceKey("../hf.co/nomic-ai/nomic:Q8_0", 768).fileKey()
        val trickyB = VectorSpaceKey("../hf.co/nomic-ai/nomic/Q8_0", 768).fileKey()
        val dimChanged = VectorSpaceKey("../hf.co/nomic-ai/nomic:Q8_0", 1024).fileKey()
        val blank = VectorSpaceKey("   ", 0).fileKey()

        val safePattern = Regex("^[a-z0-9._-]+$")
        assertTrue(safePattern.matches(trickyA))
        assertTrue(safePattern.matches(trickyB))
        assertTrue(safePattern.matches(dimChanged))
        assertTrue(safePattern.matches(blank))
        assertFalse(trickyA.contains(".."))
        assertNotEquals(trickyA, trickyB)
        assertNotEquals(trickyA, dimChanged)
    }

    @Test
    fun switchingEmbeddingModelOrDimensionsIsolatesStoresWithoutMismatch() = runTest {
        val tempRoot = Files.createTempDirectory("looma-vector-isolation-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = Vault(VaultId("v-iso"), vaultDir.canonicalPath)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val vaultProvider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vault
        }
        val noteFiles = NoteFiles()
        val indexStore = InMemoryIndexStore(noteFiles)
        val noteStore = NoteStore(vaultProvider, indexStore)
        val noteIndex = NoteIndex(indexStore, noteFiles, vaultProvider, noteStore, scope)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val session = LocalModelSession(StaticMemoryMonitor())

        var activeModelId = "nomic-embed-text"
        var activeDimensions = 4

        val dynamicEmbedder = object : EmbeddingRuntime {
            override val isReady: Boolean = true
            override val backend: String = "test-http"
            override val dimensions: Int get() = activeDimensions
            override suspend fun document(text: String, title: String): FloatArray =
                FloatArray(activeDimensions) { if (it == 0) 1f else 0f }
            override suspend fun query(text: String): FloatArray =
                FloatArray(activeDimensions) { if (it == 0) 1f else 0f }
            override fun close() = Unit
        }

        lateinit var repository: SemanticSearchRepository
        repository = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = vaultProvider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
            workFactory = { _, _ ->
                DesktopSemanticWorkPort(
                    runner = runner,
                    currentVault = vaultFlow,
                    requireCurrentVault = { vault },
                    storeProvider = { repository.store },
                    modelIsReady = { true },
                    downloadModel = null,
                    rebuildIndex = { target, incremental, onProgress ->
                        repository.rebuildIndex(target, incremental, onProgress)
                    },
                )
            },
            embedderFactory = { dynamicEmbedder },
            modelAvailable = { true },
            vectorSpaceId = { VectorSpaceKey(activeModelId, activeDimensions).fileKey() },
        )

        try {
            val note = noteStore.create(
                title = "Alpha Note",
                content = "# Alpha Note\n\nVector isolation keeps embeddings clean.",
            )
            val listing = noteIndex.refresh(force = true)

            repository.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }
            val store4 = repository.store.databaseFile
            val hits4 = repository.search("isolation", listing.items, limit = 5)
            assertEquals(listOf(note.id), hits4.map { it.id })

            activeModelId = "mxbai-embed-large"
            activeDimensions = 8
            repository.notifyModelChanged()

            val store8 = repository.store.databaseFile
            assertNotEquals(store4, store8)
            assertFalse(repository.store.hasDocuments(vault.id))

            repository.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }
            val hits8 = repository.search("isolation", listing.items, limit = 5)
            assertEquals(listOf(note.id), hits8.map { it.id })
        } finally {
            repository.close()
            runner.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun searchRecoversFromVectorDimensionMismatchByResettingAndEnqueueingRebuild() = runTest {
        val tempRoot = Files.createTempDirectory("looma-vector-recovery-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = Vault(VaultId("v-rec"), vaultDir.canonicalPath)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val vaultProvider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vault
        }
        val noteFiles = NoteFiles()
        val indexStore = InMemoryIndexStore(noteFiles)
        val noteStore = NoteStore(vaultProvider, indexStore)
        val noteIndex = NoteIndex(indexStore, noteFiles, vaultProvider, noteStore, scope)
        val session = LocalModelSession(StaticMemoryMonitor())

        var runtimeDimensions = 4
        val enqueueIndexCalls = AtomicInteger(0)

        val embedder = object : EmbeddingRuntime {
            override val isReady: Boolean = true
            override val backend: String = "test-http"
            override val dimensions: Int get() = runtimeDimensions
            override suspend fun document(text: String, title: String): FloatArray =
                FloatArray(runtimeDimensions) { if (it == 0) 1f else 0f }
            override suspend fun query(text: String): FloatArray =
                FloatArray(runtimeDimensions) { if (it == 0) 1f else 0f }
            override fun close() = Unit
        }

        val recordingWorkPort = object : SemanticWorkPort {
            override val supported: Boolean = true
            override val modelState: Flow<SemanticWorkState> = MutableStateFlow(SemanticWorkState.Ready)
            override val indexState: Flow<SemanticWorkState> = MutableStateFlow(SemanticWorkState.Ready)
            override val hasIndex: Flow<Boolean> = MutableStateFlow(true)
            override suspend fun enqueueDownload() = Unit
            override suspend fun cancelDownload() = Unit
            override suspend fun notifyModelChanged() = Unit
            override suspend fun enqueueIndex() {
                enqueueIndexCalls.incrementAndGet()
            }
            override suspend fun enqueueUpdates(vault: Vault) = Unit
            override suspend fun cancelIndex() = Unit
            override suspend fun cancelIndex(vaultId: VaultId) = Unit
        }

        val repository = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = vaultProvider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
            workFactory = { _, _ -> recordingWorkPort },
            embedderFactory = { embedder },
            modelAvailable = { true },
            vectorSpaceId = { VectorSpaceKey("shared-alias", 4).fileKey() },
            recoverFromDimensionMismatch = true,
        )

        try {
            val note = noteStore.create(
                title = "Recovery Note",
                content = "# Recovery Note\n\nSame alias returned different vector dimensions.",
            )
            val listing = noteIndex.refresh(force = true)

            repository.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }
            assertTrue(repository.store.hasDocuments(vault.id))

            runtimeDimensions = 8
            var threwIndexMissing = false
            try {
                repository.search("recovery", listing.items, limit = 5)
            } catch (_: SemanticIndexMissingException) {
                threwIndexMissing = true
            }
            assertTrue(threwIndexMissing)
            assertEquals(1, enqueueIndexCalls.get())
            assertFalse(repository.store.hasDocuments(vault.id))

            repository.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }
            val recoveredHits = repository.search("recovery", listing.items, limit = 5)
            assertEquals(listOf(note.id), recoveredHits.map { it.id })
        } finally {
            repository.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    private class StaticMemoryMonitor : SystemMemoryMonitor {
        override fun totalRamBytes(): Long = 16L * 1024 * 1024 * 1024
        override fun isLowMemoryDevice(): Boolean = false
        override fun registerPressureListener(listener: () -> Unit): AutoCloseable = AutoCloseable {}
    }
}

package com.example.looma.feature.search.data.semantic

import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.work.DesktopWorkRunner
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticSearchRepositoryPendingResumeTest {

    private val memoryMonitor = object : SystemMemoryMonitor {
        override fun totalRamBytes(): Long = 16L * 1024 * 1024 * 1024
        override fun isLowMemoryDevice(): Boolean = false
        override fun registerPressureListener(listener: () -> Unit): AutoCloseable = AutoCloseable {}
    }

    private fun fakeEmbedder(): EmbeddingRuntime = object : EmbeddingRuntime {
        override val dimensions: Int = 4
        override suspend fun document(text: String, title: String): FloatArray = floatArrayOf(1f, 0f, 0f, 0f)
        override suspend fun query(text: String): FloatArray = floatArrayOf(1f, 0f, 0f, 0f)
        override fun close() {}
    }

    private fun prepareStoreWithPending(appPaths: AppPaths, vault: Vault, enabled: Boolean) {
        val dbFile = File(
            appPaths.noBackupSubdirPath("semantic-search"),
            "passages-${EmbeddingModelCatalog.VECTOR_SPACE_ID}.db",
        )
        PassageVectorStore(dbFile).use { store ->
            store.complete(vault.id)
            store.markInitialized(vault.id)
            if (enabled) {
                store.enable(vault.id)
            } else {
                store.disable(vault.id)
            }
            store.mark(vault.id, listOf(NotePath("note.md")))
        }
    }

    @Test
    fun autoResumesPendingDirtyRowsOnStartupAndTransitionsPartialToReady() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-sem-resume-startup-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        File(vaultDir, "note.md").writeText("# Hello\n\nSemantic content to index.", Charsets.UTF_8)
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val vault = Vault(VaultId("v-resume"), vaultDir.canonicalPath)
        prepareStoreWithPending(appPaths, vault, enabled = true)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val provider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vaultFlow.value!!
        }
        val noteFiles = NoteFiles()
        val indexStore = InMemoryIndexStore(noteFiles)
        val noteStore = NoteStore(provider, indexStore)
        val noteIndex = NoteIndex(indexStore, noteFiles, provider, noteStore, scope)
        val session = LocalModelSession(memoryMonitor)
        lateinit var repo: SemanticSearchRepository
        repo = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = provider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
            workFactory = { _, _ ->
                DesktopSemanticWorkPort(
                    runner = runner,
                    currentVault = provider.currentVault,
                    requireCurrentVault = provider::requireCurrentVault,
                    storeProvider = { repo.store },
                    modelIsReady = { true },
                    rebuildIndex = { target, incremental, onProgress ->
                        repo.rebuildIndex(target, incremental, onProgress)
                    },
                )
            },
            embedderFactory = { fakeEmbedder() },
            modelAvailable = { true },
        )
        try {
            val ready = withTimeout(5_000) {
                repo.indexState.first { it == SemanticWorkState.Ready }
            }
            assertEquals(SemanticWorkState.Ready, ready)
            assertFalse(repo.store.hasPending(vault.id))
        } finally {
            repo.close()
            runner.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun autoResumesPendingDirtyRowsOnVaultSwitchAndModelReadyChange() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-sem-resume-switch-").toFile()
        val vaultADir = File(tempRoot, "vaultA").apply { mkdirs() }
        val vaultBDir = File(tempRoot, "vaultB").apply { mkdirs() }
        File(vaultBDir, "note.md").writeText("# Vault B\n\nPending note.", Charsets.UTF_8)
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val vaultA = Vault(VaultId("v-a"), vaultADir.canonicalPath)
        val vaultB = Vault(VaultId("v-b"), vaultBDir.canonicalPath)
        prepareStoreWithPending(appPaths, vaultB, enabled = true)

        val modelReady = AtomicBoolean(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val vaultFlow = MutableStateFlow<Vault?>(vaultA)
        val provider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vaultFlow.value!!
        }
        val noteFiles = NoteFiles()
        val indexStore = InMemoryIndexStore(noteFiles)
        val noteStore = NoteStore(provider, indexStore)
        val noteIndex = NoteIndex(indexStore, noteFiles, provider, noteStore, scope)
        val session = LocalModelSession(memoryMonitor)
        lateinit var repo: SemanticSearchRepository
        repo = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = provider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
            workFactory = { _, _ ->
                DesktopSemanticWorkPort(
                    runner = runner,
                    currentVault = provider.currentVault,
                    requireCurrentVault = provider::requireCurrentVault,
                    storeProvider = { repo.store },
                    modelIsReady = { modelReady.get() },
                    rebuildIndex = { target, incremental, onProgress ->
                        repo.rebuildIndex(target, incremental, onProgress)
                    },
                )
            },
            embedderFactory = { fakeEmbedder() },
            modelAvailable = { modelReady.get() },
        )
        try {
            vaultFlow.value = vaultB
            val partial = withTimeout(5_000) {
                repo.indexState.first { it == SemanticWorkState.Partial }
            }
            assertEquals(SemanticWorkState.Partial, partial)
            assertTrue(repo.store.hasPending(vaultB.id))

            modelReady.set(true)
            repo.notifyModelChanged()
            val ready = withTimeout(5_000) {
                repo.indexState.first { it == SemanticWorkState.Ready }
            }
            assertEquals(SemanticWorkState.Ready, ready)
            assertFalse(repo.store.hasPending(vaultB.id))
        } finally {
            repo.close()
            runner.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun doesNotResumePendingDirtyRowsWhenIndexingIsDisabled() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-sem-resume-disabled-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        File(vaultDir, "note.md").writeText("# Disabled", Charsets.UTF_8)
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val vault = Vault(VaultId("v-disabled"), vaultDir.canonicalPath)
        prepareStoreWithPending(appPaths, vault, enabled = false)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DesktopWorkRunner(parentScope = scope, delayFn = {})
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val provider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vaultFlow.value!!
        }
        val noteFiles = NoteFiles()
        val indexStore = InMemoryIndexStore(noteFiles)
        val noteStore = NoteStore(provider, indexStore)
        val noteIndex = NoteIndex(indexStore, noteFiles, provider, noteStore, scope)
        val session = LocalModelSession(memoryMonitor)
        lateinit var repo: SemanticSearchRepository
        repo = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = provider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
            workFactory = { _, _ ->
                DesktopSemanticWorkPort(
                    runner = runner,
                    currentVault = provider.currentVault,
                    requireCurrentVault = provider::requireCurrentVault,
                    storeProvider = { repo.store },
                    modelIsReady = { true },
                    rebuildIndex = { target, incremental, onProgress ->
                        repo.rebuildIndex(target, incremental, onProgress)
                    },
                )
            },
            embedderFactory = { fakeEmbedder() },
            modelAvailable = { true },
        )
        try {
            val state = withTimeout(5_000) {
                repo.indexState.first { it == SemanticWorkState.Cancelled }
            }
            assertEquals(SemanticWorkState.Cancelled, state)
            assertTrue(repo.store.hasPending(vault.id))
        } finally {
            repo.close()
            runner.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }
}

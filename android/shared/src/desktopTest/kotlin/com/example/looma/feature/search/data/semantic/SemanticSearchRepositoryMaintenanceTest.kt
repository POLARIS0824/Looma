package com.example.looma.feature.search.data.semantic

import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticSearchRepositoryMaintenanceTest {

    private fun memoryMonitor(): SystemMemoryMonitor = object : SystemMemoryMonitor {
        override fun totalRamBytes(): Long = 16L * 1024 * 1024 * 1024
        override fun isLowMemoryDevice(): Boolean = false
        override fun registerPressureListener(listener: () -> Unit): AutoCloseable = AutoCloseable {}
    }

    private class FakeWorkPort : SemanticWorkPort {
        val updateEnqueues = AtomicInteger(0)
        override val supported: Boolean = true
        override val modelState: Flow<SemanticWorkState> = MutableStateFlow(SemanticWorkState.Ready)
        override val indexState: Flow<SemanticWorkState> = MutableStateFlow(SemanticWorkState.Ready)
        override val hasIndex: Flow<Boolean> = MutableStateFlow(true)
        override suspend fun enqueueDownload() {}
        override suspend fun cancelDownload() {}
        override suspend fun notifyModelChanged() {}
        override suspend fun enqueueIndex() {}
        override suspend fun enqueueUpdates(vault: Vault) {
            updateEnqueues.incrementAndGet()
        }
        override suspend fun cancelIndex() {}
        override suspend fun cancelIndex(vaultId: VaultId) {}
    }

    @Test
    fun rebuildIndexUsesSingleSkippedPathsQueryOnUnchangedMultiHundredNoteVault() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-repo-rebuild-skipped-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val noteCount = 250
        for (i in 0 until noteCount) {
            File(vaultDir, "note_%04d.md".format(i)).writeText("# Note $i\n\nContent for note $i.", Charsets.UTF_8)
        }
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val vault = Vault(VaultId("v-rebuild-skipped"), vaultDir.canonicalPath)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val provider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vaultFlow.value!!
        }
        val noteFiles = NoteFiles()
        val indexStore = InMemoryIndexStore(noteFiles)
        val noteStore = NoteStore(provider, indexStore)
        val noteIndex = NoteIndex(indexStore, noteFiles, provider, noteStore, scope)
        val session = LocalModelSession(memoryMonitor())
        val embedCalls = AtomicInteger(0)
        val workPort = FakeWorkPort()
        val repo = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = provider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
            workFactory = { _, _ -> workPort },
            embedderFactory = {
                object : EmbeddingRuntime {
                    override val dimensions: Int = 8
                    override suspend fun document(text: String, title: String): FloatArray {
                        embedCalls.incrementAndGet()
                        return FloatArray(8).also { it[0] = 1f }
                    }
                    override suspend fun query(text: String): FloatArray = FloatArray(8).also { it[0] = 1f }
                    override fun close() {}
                }
            },
            modelAvailable = { true },
        )
        try {
            repo.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }
            assertEquals(noteCount, embedCalls.get())

            val skippedA = NoteId(vault.id, NotePath("note_0010.md"))
            val skippedB = NoteId(vault.id, NotePath("note_0200.md"))
            repo.store.markSkipped(skippedA, true)
            repo.store.markSkipped(skippedB, true)

            val skippedQueriesBefore = repo.store.totalSkippedQueries
            val embedsBefore = embedCalls.get()

            repo.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }

            assertEquals(skippedQueriesBefore + 1, repo.store.totalSkippedQueries)
            assertEquals(embedsBefore, embedCalls.get())
            assertTrue(repo.store.skippedPaths(vault.id).isEmpty())
        } finally {
            repo.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun searchUsesZeroSkippedQueriesWhenNoneMissingAndSingleQueryWhenMissingNotesExist() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-repo-search-skipped-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val indexedCount = 40
        for (i in 0 until indexedCount) {
            File(vaultDir, "indexed_%03d.md".format(i)).writeText("# Indexed $i\n\nBody $i.", Charsets.UTF_8)
        }
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val vault = Vault(VaultId("v-search-skipped"), vaultDir.canonicalPath)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vaultFlow = MutableStateFlow<Vault?>(vault)
        val provider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = vaultFlow
            override suspend fun requireCurrentVault(): Vault = vaultFlow.value!!
        }
        val noteFiles = NoteFiles()
        val indexStore = InMemoryIndexStore(noteFiles)
        val noteStore = NoteStore(provider, indexStore)
        val noteIndex = NoteIndex(indexStore, noteFiles, provider, noteStore, scope)
        val session = LocalModelSession(memoryMonitor())
        val workPort = FakeWorkPort()
        val repo = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = provider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
            workFactory = { _, _ -> workPort },
            embedderFactory = {
                object : EmbeddingRuntime {
                    override val dimensions: Int = 8
                    override suspend fun document(text: String, title: String): FloatArray =
                        FloatArray(8).also { it[0] = 1f }
                    override suspend fun query(text: String): FloatArray =
                        FloatArray(8).also { it[0] = 1f }
                    override fun close() {}
                }
            },
            modelAvailable = { true },
        )
        try {
            repo.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }

            val indexedEntries = (0 until indexedCount).map { i ->
                NoteEntry(
                    id = NoteId(vault.id, NotePath("indexed_%03d.md".format(i))),
                    title = "Indexed $i",
                    modifiedAt = Instant.EPOCH,
                    tags = emptySet(),
                    coverPath = null,
                    markdownSnippet = "",
                )
            }

            val skippedQueriesBeforePresent = repo.store.totalSkippedQueries
            val hits = repo.search("Indexed", indexedEntries, limit = 5)
            assertEquals(5, hits.size)
            assertEquals(skippedQueriesBeforePresent, repo.store.totalSkippedQueries)
            assertEquals(0, workPort.updateEnqueues.get())

            val missingEntries = (0 until 30).map { i ->
                val path = NotePath("missing_%03d.md".format(i))
                if (i < 10) {
                    repo.store.markSkipped(NoteId(vault.id, path), true)
                }
                NoteEntry(
                    id = NoteId(vault.id, path),
                    title = "Missing $i",
                    modifiedAt = Instant.EPOCH,
                    tags = emptySet(),
                    coverPath = null,
                    markdownSnippet = "",
                )
            }

            val skippedQueriesBeforeMissing = repo.store.totalSkippedQueries
            val hitsWithMissing = repo.search("Indexed", indexedEntries + missingEntries, limit = 5)
            assertEquals(5, hitsWithMissing.size)
            assertEquals(skippedQueriesBeforeMissing + 1, repo.store.totalSkippedQueries)
            assertEquals(1, workPort.updateEnqueues.get())

            val expectedDirty = (10 until 30).map { NotePath("missing_%03d.md".format(it)) }.toSet()
            assertEquals(expectedDirty, repo.store.dirty(vault.id).keys)
        } finally {
            repo.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }
}

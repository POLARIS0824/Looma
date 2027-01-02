package com.example.looma.feature.search.data.semantic

import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.core.localmodel.DesktopEmbeddingRuntime
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalModelBusyException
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
import com.example.looma.core.work.DesktopWorkRunner
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SemanticSearchRepositoryPendingResumeTest {

    private val memoryMonitor = staticMemoryMonitor(lowMemory = false)

    private fun staticMemoryMonitor(lowMemory: Boolean): SystemMemoryMonitor = object : SystemMemoryMonitor {
        override fun totalRamBytes(): Long = if (lowMemory) 4L * 1024 * 1024 * 1024 else 16L * 1024 * 1024 * 1024
        override fun isLowMemoryDevice(): Boolean = lowMemory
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

    @Test
    fun desktopEmbeddingRuntimeRebuildAndSearchCompleteWithoutDeadlockOnNormalAndLowMemoryMonitors() = runBlocking {
        verifyDesktopEmbeddingRebuildAndSearch(lowMemory = false)
        verifyDesktopEmbeddingRebuildAndSearch(lowMemory = true)
    }

    private suspend fun verifyDesktopEmbeddingRebuildAndSearch(lowMemory: Boolean) {
        val tempRoot = Files.createTempDirectory("looma-sem-desktop-deadlock-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        File(vaultDir, "note.md").writeText("# Aurora\n\nDesktop semantic indexing and search.", Charsets.UTF_8)
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val vault = Vault(VaultId("v-desktop-$lowMemory"), vaultDir.canonicalPath)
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
        val session = LocalModelSession(staticMemoryMonitor(lowMemory))
        val client = HttpClient(
            MockEngine { _ ->
                respond(
                    content = "{\"data\":[{\"embedding\":[3.0,4.0,0.0,0.0]}]}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        val embeddingRuntime = DesktopEmbeddingRuntime(
            httpClient = client,
            configProvider = {
                DesktopEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "embeddinggemma",
                    dimensions = 4,
                )
            },
        )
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
                    modelIsReady = { embeddingRuntime.isReady },
                    rebuildIndex = { target, incremental, onProgress ->
                        repo.rebuildIndex(target, incremental, onProgress)
                    },
                )
            },
            embedderFactory = { embeddingRuntime },
            modelAvailable = { embeddingRuntime.isReady },
        )
        try {
            withTimeout(5_000) {
                repo.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }
            }
            val candidate = NoteEntry(
                id = NoteId(vault.id, NotePath("note.md")),
                title = "Aurora",
                modifiedAt = Instant.EPOCH,
                tags = emptySet(),
                coverPath = null,
                markdownSnippet = "",
            )
            val results = withTimeout(5_000) {
                repo.search("Aurora", listOf(candidate), limit = 5)
            }
            assertEquals(1, results.size)
            assertEquals(candidate.id, results.single().id)
        } finally {
            repo.close()
            runner.close()
            client.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun lowMemorySessionRespectsWaitForGenerationAndRejectsSearchDuringActiveGenerationLease() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-sem-low-mem-lease-").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        File(vaultDir, "note.md").writeText("# Aurora\n\nInitial indexed content.", Charsets.UTF_8)
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val vault = Vault(VaultId("v-low-mem-lease"), vaultDir.canonicalPath)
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
        val session = LocalModelSession(staticMemoryMonitor(lowMemory = true))
        val requestCount = AtomicInteger(0)
        val client = HttpClient(
            MockEngine { _ ->
                requestCount.incrementAndGet()
                respond(
                    content = "{\"data\":[{\"embedding\":[1.0,0.0,0.0,0.0]}]}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        val embeddingRuntime = DesktopEmbeddingRuntime(
            httpClient = client,
            configProvider = {
                DesktopEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "embeddinggemma",
                    dimensions = 4,
                )
            },
        )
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
                    modelIsReady = { embeddingRuntime.isReady },
                    rebuildIndex = { target, incremental, onProgress ->
                        repo.rebuildIndex(target, incremental, onProgress)
                    },
                )
            },
            embedderFactory = { embeddingRuntime },
            modelAvailable = { embeddingRuntime.isReady },
        )
        try {
            withTimeout(5_000) {
                repo.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }
            }
            val initialRequests = requestCount.get()
            assertTrue(initialRequests > 0)

            File(vaultDir, "second.md").writeText("# Nebula\n\nSecond indexed note.", Charsets.UTF_8)
            val entry1 = NoteEntry(
                id = NoteId(vault.id, NotePath("note.md")),
                title = "Aurora",
                modifiedAt = Instant.EPOCH,
                tags = emptySet(),
                coverPath = null,
                markdownSnippet = "",
            )
            val entry2 = NoteEntry(
                id = NoteId(vault.id, NotePath("second.md")),
                title = "Nebula",
                modifiedAt = Instant.EPOCH,
                tags = emptySet(),
                coverPath = null,
                markdownSnippet = "",
            )

            val leaseEntered = CompletableDeferred<Unit>()
            val releaseLease = CompletableDeferred<Unit>()
            val leaseJob = launch(Dispatchers.Default) {
                session.leaseGeneration {
                    leaseEntered.complete(Unit)
                    releaseLease.await()
                }
            }
            withTimeout(5_000) { leaseEntered.await() }

            try {
                repo.search("Aurora", listOf(entry1), limit = 5)
                fail("Expected LocalModelBusyException while generation lease is active on low-memory monitor")
            } catch (_: LocalModelBusyException) {
            }

            val rebuildJob = async(Dispatchers.Default) {
                repo.rebuildIndex(SemanticVaultTarget(vault), incremental = false) { _, _ -> }
            }
            delay(150)
            assertFalse(rebuildJob.isCompleted)
            assertEquals(initialRequests, requestCount.get())

            releaseLease.complete(Unit)
            withTimeout(5_000) { leaseJob.join() }
            withTimeout(5_000) { rebuildJob.await() }
            assertTrue(requestCount.get() > initialRequests)

            val results = withTimeout(5_000) {
                repo.search("Nebula", listOf(entry2), limit = 5)
            }
            assertEquals(1, results.size)
            assertEquals(entry2.id, results.single().id)
        } finally {
            repo.close()
            runner.close()
            client.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }
}

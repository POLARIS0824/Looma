package com.example.looma.feature.search.data.semantic

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.EmbeddingGemma
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.search.domain.semanticChunks
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowVMRuntime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SemanticSearchLockContentionRegressionTest {
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var indexDb: IndexDatabase
    private lateinit var vaultDir: File
    private lateinit var vaults: VaultRepository
    private lateinit var noteFiles: NoteFiles
    private lateinit var noteIndex: NoteIndex
    private lateinit var vault: Vault
    private val repositories = mutableListOf<SemanticSearchRepository>()

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        context = app
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        ShadowVMRuntime.setIs64Bit(true)
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setWorkerFactory(NoOpWorkerFactory())
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build(),
        )
        indexDb = Room.inMemoryDatabaseBuilder(context, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-semantic-lock-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        vaults = VaultRepository(context, VaultStorageAccess(context), scope)
        runBlocking {
            assertNull(withTimeout(5_000) { vaults.connect(vaultDir) })
            vault = withTimeout(5_000) { vaults.currentVault.first() }!!
        }
        noteFiles = NoteFiles()
        val indexStore = IndexStore(indexDb, noteFiles)
        val noteStore = NoteStore(vaults, indexStore)
        noteIndex = NoteIndex(indexStore, noteFiles, vaults, noteStore, scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
        repositories.forEach { runCatching { it.store.close() } }
        repositories.clear()
        indexDb.close()
        WorkManagerTestInitHelper.closeWorkDatabase()
        context.noBackupFilesDir.resolve("semantic-search").deleteRecursively()
        vaultDir.deleteRecursively()
    }

    @Test
    fun interactiveSearchEntersAfterAtMostOneChunkDuring60ChunkIndex() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        val repository = createRepository(session)

        val seedPath = NotePath("seed.md")
        val seedContent = "# Seed\nAlpha searchable baseline note."
        writeNote(seedPath, seedContent)

        val openCount = AtomicInteger(0)
        val closeCount = AtomicInteger(0)
        val chunksCompleted = AtomicInteger(0)
        val firstLongChunkEntered = CompletableDeferred<Unit>()
        val searchEnteredAtChunks = AtomicInteger(-1)
        val searchWaitNanos = AtomicLong(-1L)
        var searchRequestedAtNanos = 0L

        repository.embedderFactory = {
            openCount.incrementAndGet()
            object : SemanticEmbedder {
                override suspend fun document(text: String, title: String): FloatArray {
                    if (title == "long") {
                        firstLongChunkEntered.complete(Unit)
                        delay(CHUNK_DELAY_MS)
                        chunksCompleted.incrementAndGet()
                        return unitVector(1)
                    }
                    return unitVector(0)
                }

                override suspend fun query(text: String): FloatArray {
                    searchWaitNanos.set(System.nanoTime() - searchRequestedAtNanos)
                    searchEnteredAtChunks.set(chunksCompleted.get())
                    return unitVector(0)
                }

                override fun close() {
                    closeCount.incrementAndGet()
                }
            }
        }

        repository.rebuildIndex(SemanticVaultTarget(vault)) { _, _ -> }
        assertEquals(1, openCount.get())
        assertEquals(1, closeCount.get())

        val longPath = NotePath("long.md")
        val longContent = buildMultiChunkNote(CHUNK_COUNT)
        assertEquals(CHUNK_COUNT, semanticChunks(longContent).size)
        writeNote(longPath, longContent)

        openCount.set(0)
        closeCount.set(0)
        chunksCompleted.set(0)

        val indexJob = launch(Dispatchers.Default) {
            repository.rebuildIndex(SemanticVaultTarget(vault)) { _, _ -> }
        }

        withTimeout(5_000) { firstLongChunkEntered.await() }
        searchRequestedAtNanos = System.nanoTime()
        val seedId = NoteId(vault.id, seedPath)
        val results = withTimeout(5_000) {
            repository.search("alpha", listOf(noteEntry(seedId, "seed")))
        }

        assertTrue(
            "Expected interactive search to enter after at most 1 chunk, but waited for ${searchEnteredAtChunks.get()} chunks",
            searchEnteredAtChunks.get() in 0..1,
        )
        val waitMs = searchWaitNanos.get() / 1_000_000L
        assertTrue(
            "Expected interactive search wait ($waitMs ms) to be far below full 60-chunk duration (${CHUNK_COUNT * CHUNK_DELAY_MS} ms)",
            waitMs < CHUNK_COUNT * CHUNK_DELAY_MS / 3,
        )
        assertEquals(listOf(seedId), results.map { it.id })

        withTimeout(10_000) { indexJob.join() }

        assertEquals(CHUNK_COUNT, chunksCompleted.get())
        assertEquals("Expected EmbeddingGemma to be reused across all 60 chunks without reloading", 1, openCount.get())
        assertEquals("Expected final session.release to close embedder once", 1, closeCount.get())
        val longId = NoteId(vault.id, longPath)
        val longRevision = NoteRevision.of(longContent.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
        assertTrue(repository.store.current(longId, longRevision))
    }

    @Test
    fun lowMemoryGenerationPreemptsIndexingAfterAtMostOneChunkAndResumesCleanly() = runBlocking {
        val session = LocalModelSession(lowMemory = { true })
        val repository = createRepository(session)

        val longPath = NotePath("long.md")
        val longContent = buildMultiChunkNote(CHUNK_COUNT)
        assertEquals(CHUNK_COUNT, semanticChunks(longContent).size)
        writeNote(longPath, longContent)

        val openCount = AtomicInteger(0)
        val closeCount = AtomicInteger(0)
        val chunksCompleted = AtomicInteger(0)
        val firstChunkEntered = CompletableDeferred<Unit>()

        repository.embedderFactory = {
            openCount.incrementAndGet()
            object : SemanticEmbedder {
                override suspend fun document(text: String, title: String): FloatArray {
                    firstChunkEntered.complete(Unit)
                    delay(CHUNK_DELAY_MS)
                    chunksCompleted.incrementAndGet()
                    return unitVector(2)
                }

                override suspend fun query(text: String): FloatArray = unitVector(2)

                override fun close() {
                    closeCount.incrementAndGet()
                }
            }
        }

        val indexJob = launch(Dispatchers.Default) {
            repository.rebuildIndex(SemanticVaultTarget(vault)) { _, _ -> }
        }

        withTimeout(5_000) { firstChunkEntered.await() }

        val generationRequestedAtNanos = System.nanoTime()
        var generationWaitMs = -1L
        var chunksBeforeGeneration = -1
        var chunksAfterGenerationHold = -1
        var closeCountWhenGenerationEntered = -1

        withTimeout(5_000) {
            session.leaseGeneration {
                session.use(
                    model = LocalModelSession.Model.Generation,
                    idleMillis = null,
                    onClose = {},
                ) {
                    generationWaitMs = (System.nanoTime() - generationRequestedAtNanos) / 1_000_000L
                    chunksBeforeGeneration = chunksCompleted.get()
                    closeCountWhenGenerationEntered = closeCount.get()
                    delay(CHUNK_DELAY_MS * 5)
                    chunksAfterGenerationHold = chunksCompleted.get()
                }
            }
        }

        assertTrue(
            "Expected low-memory Generation to preempt after at most 1 chunk, but waited for $chunksBeforeGeneration chunks",
            chunksBeforeGeneration in 0..1,
        )
        assertTrue(
            "Expected Generation wait ($generationWaitMs ms) to be far below full 60-chunk duration",
            generationWaitMs < CHUNK_COUNT * CHUNK_DELAY_MS / 3,
        )
        assertEquals("Expected low-memory Generation to evict embedding model", 1, closeCountWhenGenerationEntered)
        assertEquals(
            "Expected background indexing to stay paused while Generation lease is active",
            chunksBeforeGeneration,
            chunksAfterGenerationHold,
        )

        withTimeout(10_000) { indexJob.join() }

        assertEquals(CHUNK_COUNT, chunksCompleted.get())
        assertEquals("Expected embedder to open once initially and once after eviction", 2, openCount.get())
        assertEquals("Expected embedder to close once on eviction and once on final release", 2, closeCount.get())
        val longId = NoteId(vault.id, longPath)
        val longRevision = NoteRevision.of(longContent.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
        assertTrue(repository.store.current(longId, longRevision))
        assertEquals(listOf(longId), repository.store.rank(vault.id, unitVector(2)).map { it.id })
    }

    @Test
    fun indexingPreservesDeduplicationRevisionVerificationAndStaleRequeueing() = runBlocking {
        val session = LocalModelSession(lowMemory = { false })
        val repository = createRepository(session)

        val dedupPath = NotePath("dedup.md")
        val dedupContent = """
            # Shared
            Repeated passage body for deduplication verification.

            # Shared
            Repeated passage body for deduplication verification.

            # Unique
            Distinct passage body for ranking verification.
        """.trimIndent()
        writeNote(dedupPath, dedupContent)

        val stalePath = NotePath("stale.md")
        val initialStaleContent = "# Stale\nInitial content before external edit."
        writeNote(stalePath, initialStaleContent)

        val racyPath = NotePath("racy.md")
        val racyInitial = "# Race\nFirst version of note modified during indexing."
        val racyUpdated = "# Race\nSecond version written before verify."
        writeNote(racyPath, racyInitial)

        val dedupEmbedCalls = AtomicInteger(0)
        val racyMutated = AtomicInteger(0)
        repository.embedderFactory = {
            object : SemanticEmbedder {
                override suspend fun document(text: String, title: String): FloatArray {
                    if (title == "dedup") {
                        dedupEmbedCalls.incrementAndGet()
                        return if (text.contains("Distinct")) unitVector(4) else unitVector(3)
                    }
                    if (title == "racy" && racyMutated.compareAndSet(0, 1)) {
                        writeNote(racyPath, racyUpdated, bumpModifiedAt = true)
                    }
                    return unitVector(5)
                }

                override suspend fun query(text: String): FloatArray = unitVector(5)

                override fun close() {}
            }
        }

        repository.rebuildIndex(SemanticVaultTarget(vault)) { _, _ -> }

        assertEquals("Duplicate chunks should only be embedded once", 2, dedupEmbedCalls.get())

        val dedupId = NoteId(vault.id, dedupPath)
        val dedupRev = NoteRevision.of(dedupContent.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
        assertTrue(repository.store.current(dedupId, dedupRev))
        val rankedDedup = repository.store.rank(vault.id, unitVector(4), ids = listOf(dedupId))
        assertEquals(1, rankedDedup.size)
        assertEquals("Unique", rankedDedup.single().section)

        val racyId = NoteId(vault.id, racyPath)
        val racyUpdatedRev = NoteRevision.of(racyUpdated.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
        assertTrue(
            "Expected verify() failure to mark racy note dirty and re-index updated revision in updatePending",
            repository.store.current(racyId, racyUpdatedRev),
        )
        assertFalse(racyPath in repository.store.dirty(vault.id))

        val staleId = NoteId(vault.id, stalePath)
        writeNote(stalePath, "# Stale\nModified on disk after indexing completed.", bumpModifiedAt = true)

        val searchResults = repository.search("stale", listOf(noteEntry(staleId, "stale")))
        assertTrue("Stale note should be filtered out of search results", searchResults.isEmpty())
        assertTrue(
            "Stale note should be marked dirty for re-indexing",
            stalePath in repository.store.dirty(vault.id),
        )
    }

    private fun createRepository(session: LocalModelSession): SemanticSearchRepository =
        SemanticSearchRepository(
            context = context,
            vaults = vaults,
            noteIndex = noteIndex,
            files = noteFiles,
            session = session,
            scope = scope,
        ).apply {
            modelAvailable = { true }
            repositories += this
        }

    private fun writeNote(path: NotePath, content: String, bumpModifiedAt: Boolean = false): File {
        val file = File(vaultDir, path.relativePath)
        file.parentFile?.mkdirs()
        val previousMtime = if (file.exists()) file.lastModified() else 0L
        file.writeText(content)
        if (bumpModifiedAt) {
            file.setLastModified(maxOf(System.currentTimeMillis(), previousMtime + 2_000L))
        }
        return file
    }

    private fun buildMultiChunkNote(count: Int): String =
        (1..count).joinToString("\n\n") { index ->
            "# Section $index\nUnique body paragraph number $index for semantic indexing concurrency testing."
        }

    private fun noteEntry(id: NoteId, title: String): NoteEntry =
        NoteEntry(
            id = id,
            title = title,
            modifiedAt = Instant.EPOCH,
            tags = emptySet(),
            coverPath = null,
            markdownSnippet = "",
        )

    private fun unitVector(index: Int): FloatArray = FloatArray(EmbeddingGemma.DIMENSIONS).apply {
        this[index] = 1f
    }

    private class NoOpWorkerFactory : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker = NoOpWorker(appContext, workerParameters)
    }

    private class NoOpWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
        override fun doWork(): Result = Result.success()
    }

    private companion object {
        const val CHUNK_COUNT = 60
        const val CHUNK_DELAY_MS = 15L
    }
}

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
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.StableRead
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.search.domain.semanticChunks
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
class SemanticSearchBoundedLimitRegressionTest {
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var indexDb: IndexDatabase
    private lateinit var vaultDir: File
    private lateinit var vaults: VaultRepository
    private lateinit var countingFiles: CountingReadNoteFiles
    private lateinit var noteIndex: NoteIndex
    private lateinit var vault: Vault
    private lateinit var repository: SemanticSearchRepository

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
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-semantic-limit-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        vaults = VaultRepository(context, VaultStorageAccess(context), scope)
        runBlocking {
            assertNull(withTimeout(5_000) { vaults.connect(vaultDir) })
            vault = withTimeout(5_000) { vaults.currentVault.first() }!!
        }
        countingFiles = CountingReadNoteFiles()
        val indexStore = IndexStore(indexDb, NoteFiles())
        val noteStore = NoteStore(vaults, indexStore)
        noteIndex = NoteIndex(indexStore, NoteFiles(), vaults, noteStore, scope)
        repository = SemanticSearchRepository(
            context = context,
            vaults = vaults,
            noteIndex = noteIndex,
            files = countingFiles,
            session = LocalModelSession { false },
            scope = scope,
        ).apply {
            modelAvailable = { true }
            embedderFactory = {
                object : SemanticEmbedder {
                    override suspend fun document(text: String, title: String): FloatArray = unitVector(0)
                    override suspend fun query(text: String): FloatArray = unitVector(0)
                    override fun close() {}
                }
            }
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
        if (::repository.isInitialized) runCatching { repository.store.close() }
        indexDb.close()
        WorkManagerTestInitHelper.closeWorkDatabase()
        context.noBackupFilesDir.resolve("semantic-search").deleteRecursively()
        vaultDir.deleteRecursively()
    }

    @Test
    fun searchWithLimitFourReadsAndHashesExactlyFourOfTwentyValidPassages() = runBlocking {
        val candidates = seedRankedNotes(20)
        countingFiles.readStableCalls.set(0)

        val results = repository.search("architecture", candidates, limit = 4)

        assertEquals(4, results.size)
        assertEquals(4, countingFiles.readStableCalls.get())
    }

    @Test
    fun searchWithLimitFourAdvancesPastStalePassagesAndMarksDirty() = runBlocking {
        val candidates = seedRankedNotes(20)
        val stalePath0 = NotePath("note_00.md")
        val stalePath1 = NotePath("note_01.md")
        writeNote(stalePath0, "# Note 0\nExternally edited content 0.", bumpModifiedAt = true)
        writeNote(stalePath1, "# Note 1\nExternally edited content 1.", bumpModifiedAt = true)

        countingFiles.readStableCalls.set(0)

        val results = repository.search("architecture", candidates, limit = 4)

        assertEquals(4, results.size)
        assertEquals(6, countingFiles.readStableCalls.get())
        val resultPaths = results.map { it.id.path }.toSet()
        assertFalse(stalePath0 in resultPaths)
        assertFalse(stalePath1 in resultPaths)
        val dirty = repository.store.dirty(vault.id)
        assertTrue(stalePath0 in dirty)
        assertTrue(stalePath1 in dirty)
    }

    @Test
    fun searchCoercesLimitAndPreservesDefaultMaxResults() = runBlocking {
        val candidates = seedRankedNotes(25)

        countingFiles.readStableCalls.set(0)
        val zeroLimitResults = repository.search("architecture", candidates, limit = 0)
        assertEquals(1, zeroLimitResults.size)
        assertEquals(1, countingFiles.readStableCalls.get())

        countingFiles.readStableCalls.set(0)
        val defaultLimitResults = repository.search("architecture", candidates)
        assertEquals(SemanticSearchPort.MAX_RESULTS, defaultLimitResults.size)
        assertEquals(SemanticSearchPort.MAX_RESULTS, countingFiles.readStableCalls.get())

        countingFiles.readStableCalls.set(0)
        val overMaxResults = repository.search("architecture", candidates, limit = 50)
        assertEquals(SemanticSearchPort.MAX_RESULTS, overMaxResults.size)
        assertEquals(SemanticSearchPort.MAX_RESULTS, countingFiles.readStableCalls.get())
    }

    @Test
    fun searchWidensPastStaleOverfetchWindowAndMarksBothStaleAndMissingDirty() = runBlocking {
        val indexedCandidates = seedRankedNotes(30)
        val missingPath = NotePath("note_missing.md")
        val missingFile = writeNote(missingPath, "# Missing\nUnindexed note on disk.")
        val missingEntry = NoteEntry(
            id = NoteId(vault.id, missingPath),
            title = "Missing",
            modifiedAt = Instant.ofEpochMilli(missingFile.lastModified()),
            tags = emptySet(),
            coverPath = null,
            markdownSnippet = "# Missing",
        )
        val candidates = indexedCandidates + missingEntry

        val stalePaths = (0 until 15).map { NotePath("note_%02d.md".format(it)) }
        for ((idx, path) in stalePaths.withIndex()) {
            writeNote(path, "# Note $idx\nEdited on disk after indexing.", bumpModifiedAt = true)
        }

        val results = repository.search("architecture", candidates, limit = 4)

        assertEquals(4, results.size)
        val expectedPaths = (15 until 19).map { NotePath("note_%02d.md".format(it)) }
        assertEquals(expectedPaths, results.map { it.id.path })

        val dirty = repository.store.dirty(vault.id)
        for (path in stalePaths) {
            assertTrue("Expected stale note $path to be marked dirty", path in dirty)
        }
        assertTrue("Expected missing note $missingPath to be marked dirty", missingPath in dirty)
    }

    @Test
    fun rebuildIndexAndSearchSupportNon768DimensionsAndDetectMismatch() = runBlocking {
        val customDims = 1024
        val firstPath = NotePath("custom_first.md")
        val secondPath = NotePath("custom_second.md")
        val firstFile = writeNote(firstPath, "# First\nDesktop embedding model alpha.")
        val secondFile = writeNote(secondPath, "# Second\nDesktop embedding model beta.")
        val candidates = listOf(
            NoteEntry(
                id = NoteId(vault.id, firstPath),
                title = "First",
                modifiedAt = Instant.ofEpochMilli(firstFile.lastModified()),
                tags = emptySet(),
                coverPath = null,
                markdownSnippet = "# First",
            ),
            NoteEntry(
                id = NoteId(vault.id, secondPath),
                title = "Second",
                modifiedAt = Instant.ofEpochMilli(secondFile.lastModified()),
                tags = emptySet(),
                coverPath = null,
                markdownSnippet = "# Second",
            ),
        )

        repository.embedderFactory = {
            object : SemanticEmbedder {
                override val dimensions: Int = customDims
                override suspend fun document(text: String, title: String): FloatArray =
                    if ("alpha" in text) unitVector(0, customDims) else unitVector(1, customDims)
                override suspend fun query(text: String): FloatArray = unitVector(0, customDims)
                override fun close() {}
            }
        }
        repository.rebuildIndex(SemanticVaultTarget(vault), onProgress = { _, _ -> })

        val results = repository.search("alpha", candidates, limit = 2)
        assertEquals(2, results.size)
        assertEquals(firstPath, results.first().id.path)

        repository.releaseModel()
        repository.embedderFactory = {
            object : SemanticEmbedder {
                override val dimensions: Int = 512
                override suspend fun document(text: String, title: String): FloatArray = unitVector(0, 512)
                override suspend fun query(text: String): FloatArray = unitVector(0, 512)
                override fun close() {}
            }
        }

        try {
            repository.search("alpha", candidates, limit = 2)
            fail("Expected dimension mismatch exception")
        } catch (e: VectorDimensionMismatchException) {
            assertEquals(customDims, e.storedDimensions)
            assertEquals(512, e.queryDimensions)
        }
    }

    private suspend fun seedRankedNotes(count: Int): List<NoteEntry> {
        val entries = mutableListOf<NoteEntry>()
        for (i in 0 until count) {
            val path = NotePath("note_%02d.md".format(i))
            val content = "# Note $i\nArchitecture passage body for ranked note $i."
            val file = writeNote(path, content)
            val id = NoteId(vault.id, path)
            val rev = NoteRevision.of(content.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
            val fp = FileFingerprint(file.length(), file.lastModified())
            val chunks = semanticChunks(content)
            val vec = rankedVector(i, count)
            repository.store.replace(
                id = id,
                revision = rev,
                fingerprint = fp,
                chunks = chunks,
                key = { "key-$i" },
                vector = { _, _ -> vec },
                checkActive = {},
                verify = {},
            )
            entries += NoteEntry(
                id = id,
                title = "Note $i",
                modifiedAt = Instant.ofEpochMilli(file.lastModified()),
                tags = emptySet(),
                coverPath = null,
                markdownSnippet = content,
            )
        }
        repository.store.complete(vault.id)
        repository.store.markInitialized(vault.id)
        return entries
    }

    private fun rankedVector(rankIndex: Int, total: Int): FloatArray {
        val primary = 1f - (rankIndex.toFloat() / (total * 4f))
        val secondary = kotlin.math.sqrt((1f - primary * primary).coerceAtLeast(0f))
        return FloatArray(EmbeddingGemma.DIMENSIONS).apply {
            this[0] = primary
            this[1] = secondary
        }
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

    private fun unitVector(index: Int, dimensions: Int = EmbeddingGemma.DIMENSIONS): FloatArray =
        FloatArray(dimensions).apply {
            this[index] = 1f
        }

    private class CountingReadNoteFiles : NoteFiles() {
        val readStableCalls = AtomicInteger(0)

        override suspend fun readStable(vault: Vault, path: NotePath, expected: FileFingerprint): StableRead {
            readStableCalls.incrementAndGet()
            return super.readStable(vault, path, expected)
        }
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
}

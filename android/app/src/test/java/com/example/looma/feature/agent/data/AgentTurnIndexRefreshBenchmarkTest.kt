package com.example.looma.feature.agent.data

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.EmbeddingGemma
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import com.example.looma.core.note.ChangedNote
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.StableRead
import com.example.looma.core.note.VaultTree
import com.example.looma.core.note.WrittenContent
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.domain.AgentToolNames
import com.example.looma.feature.search.data.KeywordSearcher
import com.example.looma.feature.search.data.NoteSearchGateway
import com.example.looma.feature.search.data.semantic.SemanticEmbedder
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.domain.semanticChunks
import com.google.adk.kt.agents.BaseAgent
import com.google.adk.kt.agents.InvocationContext
import com.google.adk.kt.agents.RunConfig
import com.google.adk.kt.events.Event
import com.google.adk.kt.sessions.Session
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.tools.ToolContext
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureNanoTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class AgentTurnIndexRefreshBenchmarkTest {
    private lateinit var app: Application
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var semantic: SemanticSearchRepository
    private val executedSql = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        ShadowVMRuntime.setIs64Bit(true)
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder()
                .setWorkerFactory(NoOpWorkerFactory())
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build(),
        )
        db = Room.inMemoryDatabaseBuilder(app, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryCallback(
                RoomDatabase.QueryCallback { sql, _ -> executedSql += sql },
                Runnable::run,
            )
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-agent-bench-${UUID.randomUUID()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
        if (::semantic.isInitialized) runCatching { semantic.store.close() }
        db.close()
        WorkManagerTestInitHelper.closeWorkDatabase()
        app.noBackupFilesDir.resolve("semantic-search").deleteRecursively()
        vaultDir.deleteRecursively()
    }

    @Test
    fun benchmarkFiveHundredNoteVaultMultiToolTurn() = runBlocking {
        val vaults = VaultRepository(app, VaultStorageAccess(app), scope)
        assertNull(vaults.connect(vaultDir))
        val vault = vaults.requireCurrentVault()

        val indexFiles = CountingNoteFiles()
        val semanticFiles = CountingNoteFiles()
        val store = IndexStore(db, indexFiles)
        val noteStore = NoteStore(vaults, store)
        val noteIndex = NoteIndex(store, indexFiles, vaults, noteStore, scope)
        val keywordSearcher = KeywordSearcher(vaults, NoteFiles())
        semantic = SemanticSearchRepository(
            context = app,
            vaults = vaults,
            noteIndex = noteIndex,
            files = semanticFiles,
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
        val gateway = NoteSearchGateway(vaults, noteIndex, keywordSearcher, semantic)

        val noteCount = 500
        val changed = ArrayList<ChangedNote>(noteCount)
        for (i in 0 until noteCount) {
            val fileName = "note_%04d.md".format(i)
            val topic = if (i < 25) "architecture" else "journal"
            val text = buildString {
                appendLine("# Note $i")
                appendLine("Body content for $topic note $i with #tag${i % 10} and searchable details.")
                appendLine("Additional paragraph to simulate realistic Markdown note length for note $i.")
            }
            val file = File(vaultDir, fileName)
            file.writeText(text)
            val fp = FileFingerprint(file.length(), file.lastModified())
            changed += ChangedNote(
                path = NotePath(fileName),
                written = WrittenContent(text = text, fingerprint = fp),
            )
            if (i < 25) {
                val id = NoteId(vault.id, NotePath(fileName))
                val rev = NoteRevision.of(text.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
                val chunks = semanticChunks(text)
                semantic.store.replace(
                    id = id,
                    revision = rev,
                    fingerprint = fp,
                    chunks = chunks,
                    key = { "key-$i" },
                    vector = { _, _ -> unitVector(0) },
                    checkActive = {},
                    verify = {},
                )
            }
        }
        store.apply(NoteChange(vault, changed = changed))
        semantic.store.complete(vault.id)
        semantic.store.markInitialized(vault.id)

        val tools = loomaAgentTools(
            vaultId = vault.id,
            notes = noteStore,
            vaults = vaults,
            search = gateway,
        ).associateBy { it.name }

        val searchTool = tools.getValue(AgentToolNames.SEARCH_NOTES)
        val semanticTool = tools.getValue(AgentToolNames.SEMANTIC_SEARCH)
        val readTool = tools.getValue(AgentToolNames.READ_NOTE)
        val toolContext = ToolContext(
            InvocationContext(
                session = Session(SessionKey("looma_bench", vault.id.value, "bench-turn")),
                runConfig = RunConfig(),
                agent = object : BaseAgent("bench_agent", "bench") {
                    override fun runAsyncImpl(context: InvocationContext): Flow<Event> = emptyFlow()
                },
            ),
        )

        indexFiles.reset()
        semanticFiles.reset()
        executedSql.clear()

        val elapsedNanos = measureNanoTime {
            noteIndex.refresh()
            val searchResult = searchTool.run(toolContext, mapOf("query" to "architecture", "limit" to 5)) as Map<*, *>
            val semanticResult = semanticTool.run(toolContext, mapOf("query" to "architecture", "limit" to 4)) as Map<*, *>
            val read1 = readTool.run(toolContext, mapOf("path" to "note_0000.md")) as Map<*, *>
            val read2 = readTool.run(toolContext, mapOf("path" to "note_0001.md")) as Map<*, *>
            val read3 = readTool.run(toolContext, mapOf("path" to "note_0002.md")) as Map<*, *>

            assertTrue((searchResult["notes"] as List<*>).isNotEmpty())
            assertEquals(4, (semanticResult["results"] as List<*>).size)
            assertEquals("Note 0", read1["title"])
            assertEquals("Note 1", read2["title"])
            assertEquals("Note 2", read3["title"])
        }

        val roomLoadListingCalls = executedSql.count { sql ->
            sql.trimStart().startsWith("SELECT", ignoreCase = true) &&
                sql.contains("indexed_note", ignoreCase = true)
        }
        val elapsedMs = elapsedNanos / 1_000_000.0

        println(
            "AGENT_TURN_BENCHMARK (500 notes, 1 search_notes + 1 semantic_search(limit=4) + 3 read_note): " +
                "scanCalls=${indexFiles.scanCalls.get()}, roomLoadCalls=$roomLoadListingCalls, " +
                "semanticReadNoteCalls=${semanticFiles.readStableCalls.get()}, totalMs=${"%.2f".format(elapsedMs)}",
        )

        assertEquals(1, indexFiles.scanCalls.get())
        assertEquals(1, roomLoadListingCalls)
        assertEquals(4, semanticFiles.readStableCalls.get())
    }

    @Test
    fun benchmarkFiveHundredNoteVaultWarmDeferredRefreshTurn() = runBlocking {
        val vaults = VaultRepository(app, VaultStorageAccess(app), scope)
        assertNull(vaults.connect(vaultDir))
        val vault = vaults.requireCurrentVault()

        val indexFiles = CountingNoteFiles()
        val semanticFiles = CountingNoteFiles()
        val store = IndexStore(db, indexFiles)
        val noteStore = NoteStore(vaults, store)
        val noteIndex = NoteIndex(store, indexFiles, vaults, noteStore, scope)
        val keywordSearcher = KeywordSearcher(vaults, NoteFiles())
        semantic = SemanticSearchRepository(
            context = app,
            vaults = vaults,
            noteIndex = noteIndex,
            files = semanticFiles,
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
        val gateway = NoteSearchGateway(vaults, noteIndex, keywordSearcher, semantic)

        val noteCount = 500
        val changed = ArrayList<ChangedNote>(noteCount)
        for (i in 0 until noteCount) {
            val fileName = "note_%04d.md".format(i)
            val topic = if (i < 25) "architecture" else "journal"
            val text = buildString {
                appendLine("# Note $i")
                appendLine("Body content for $topic note $i with #tag${i % 10} and searchable details.")
                appendLine("Additional paragraph to simulate realistic Markdown note length for note $i.")
            }
            val file = File(vaultDir, fileName)
            file.writeText(text)
            val fp = FileFingerprint(file.length(), file.lastModified())
            changed += ChangedNote(
                path = NotePath(fileName),
                written = WrittenContent(text = text, fingerprint = fp),
            )
            if (i < 25) {
                val id = NoteId(vault.id, NotePath(fileName))
                val rev = NoteRevision.of(text.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
                val chunks = semanticChunks(text)
                semantic.store.replace(
                    id = id,
                    revision = rev,
                    fingerprint = fp,
                    chunks = chunks,
                    key = { "key-$i" },
                    vector = { _, _ -> unitVector(0) },
                    checkActive = {},
                    verify = {},
                )
            }
        }
        store.apply(NoteChange(vault, changed = changed))
        semantic.store.complete(vault.id)
        semantic.store.markInitialized(vault.id)
        noteIndex.refresh()

        var refreshedThisTurn = false
        val tools = loomaAgentTools(
            vaultId = vault.id,
            notes = noteStore,
            vaults = vaults,
            search = gateway,
            beforeSearch = {
                if (!refreshedThisTurn) {
                    noteIndex.refreshIfStale()
                    refreshedThisTurn = true
                }
            },
        ).associateBy { it.name }

        val searchTool = tools.getValue(AgentToolNames.SEARCH_NOTES)
        val semanticTool = tools.getValue(AgentToolNames.SEMANTIC_SEARCH)
        val readTool = tools.getValue(AgentToolNames.READ_NOTE)
        val toolContext = ToolContext(
            InvocationContext(
                session = Session(SessionKey("looma_bench", vault.id.value, "bench-turn-warm")),
                runConfig = RunConfig(),
                agent = object : BaseAgent("bench_agent", "bench") {
                    override fun runAsyncImpl(context: InvocationContext): Flow<Event> = emptyFlow()
                },
            ),
        )

        indexFiles.reset()
        semanticFiles.reset()
        executedSql.clear()

        val elapsedNanos = measureNanoTime {
            val searchResult = searchTool.run(toolContext, mapOf("query" to "architecture", "limit" to 5)) as Map<*, *>
            val semanticResult = semanticTool.run(toolContext, mapOf("query" to "architecture", "limit" to 4)) as Map<*, *>
            val read1 = readTool.run(toolContext, mapOf("path" to "note_0000.md")) as Map<*, *>
            val read2 = readTool.run(toolContext, mapOf("path" to "note_0001.md")) as Map<*, *>
            val read3 = readTool.run(toolContext, mapOf("path" to "note_0002.md")) as Map<*, *>

            assertTrue((searchResult["notes"] as List<*>).isNotEmpty())
            assertEquals(4, (semanticResult["results"] as List<*>).size)
            assertEquals("Note 0", read1["title"])
            assertEquals("Note 1", read2["title"])
            assertEquals("Note 2", read3["title"])
        }

        val roomLoadListingCalls = executedSql.count { sql ->
            sql.trimStart().startsWith("SELECT", ignoreCase = true) &&
                sql.contains("indexed_note", ignoreCase = true)
        }
        val elapsedMs = elapsedNanos / 1_000_000.0

        println(
            "AGENT_TURN_WARM_BENCHMARK (500 notes, 1 search_notes + 1 semantic_search(limit=4) + 3 read_note): " +
                "scanCalls=${indexFiles.scanCalls.get()}, roomLoadCalls=$roomLoadListingCalls, " +
                "semanticReadNoteCalls=${semanticFiles.readStableCalls.get()}, totalMs=${"%.2f".format(elapsedMs)}",
        )

        assertEquals(0, indexFiles.scanCalls.get())
        assertEquals(0, roomLoadListingCalls)
        assertEquals(4, semanticFiles.readStableCalls.get())
    }

    private fun unitVector(index: Int): FloatArray = FloatArray(EmbeddingGemma.DIMENSIONS).apply {
        this[index] = 1f
    }

    private class CountingNoteFiles : NoteFiles() {
        val scanCalls = AtomicInteger(0)
        val readStableCalls = AtomicInteger(0)

        fun reset() {
            scanCalls.set(0)
            readStableCalls.set(0)
        }

        override suspend fun scan(vault: Vault): VaultTree {
            scanCalls.incrementAndGet()
            return super.scan(vault)
        }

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

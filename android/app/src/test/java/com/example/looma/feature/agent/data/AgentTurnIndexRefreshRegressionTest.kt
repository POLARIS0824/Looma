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
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.EmbeddingGemma
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.MAX_MARKDOWN_BYTES
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.StableRead
import com.example.looma.core.note.VaultTree
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.data.local.LocalModelEngineManager
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.data.provider.AgentModelFactory
import com.example.looma.feature.agent.domain.AgentToolNames
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.search.api.NoteSearchOutcome
import com.example.looma.feature.search.data.KeywordSearcher
import com.example.looma.feature.search.data.NoteSearchGateway
import com.example.looma.feature.search.data.semantic.SemanticEmbedder
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.domain.semanticChunks
import com.google.adk.kt.agents.BaseAgent
import com.google.adk.kt.agents.InvocationContext
import com.google.adk.kt.agents.RunConfig
import com.google.adk.kt.events.Event
import com.google.adk.kt.memory.InMemoryMemoryService
import com.google.adk.kt.sessions.InMemorySessionService
import com.google.adk.kt.sessions.Session
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.tools.ToolContext
import io.ktor.client.HttpClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AgentTurnIndexRefreshRegressionTest {
    private lateinit var app: Application
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var secondVaultDir: File
    private lateinit var vaults: VaultRepository
    private lateinit var indexFiles: ControllableNoteFiles
    private lateinit var semanticFiles: ControllableNoteFiles
    private lateinit var indexStore: IndexStore
    private lateinit var noteStore: NoteStore
    private lateinit var noteIndex: NoteIndex
    private lateinit var semantic: SemanticSearchRepository
    private lateinit var gateway: NoteSearchGateway
    private lateinit var server: ScriptedToolAnthropicServer
    private lateinit var client: HttpClient
    private lateinit var runtime: AdkAgentRuntime
    private lateinit var clockMillis: AtomicLong
    private val warnings = CopyOnWriteArrayList<String>()
    private val executedSql = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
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
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-agent-turn-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        secondVaultDir = File(Environment.getExternalStorageDirectory(), "looma-agent-turn2-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        vaults = VaultRepository(app, VaultStorageAccess(app), scope)
        runBlocking {
            assertNull(vaults.connect(vaultDir))
        }
        clockMillis = AtomicLong(1_000L)
        warnings.clear()
        indexFiles = ControllableNoteFiles()
        semanticFiles = ControllableNoteFiles()
        indexStore = IndexStore(db, indexFiles)
        noteStore = NoteStore(vaults, indexStore)
        noteIndex = NoteIndex(indexStore, indexFiles, vaults, noteStore, scope, clockMillis = { clockMillis.get() })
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
        gateway = NoteSearchGateway(vaults, noteIndex, KeywordSearcher(vaults, NoteFiles()), semantic)
        val localRepo = LocalModelRepository(app, scope)
        val localEngine = LocalModelEngineManager(app, LocalModelSession { false }, localRepo)
        server = ScriptedToolAnthropicServer()
        client = createLoomaHttpClient()
        runtime = AdkAgentRuntime(
            notes = noteStore,
            noteIndex = noteIndex,
            vaults = vaults,
            search = gateway,
            models = AgentModelFactory(client, localEngine),
            localRuntime = localEngine,
            builtInSkills = ClasspathSkillSource(),
            disabledSkills = { emptySet() },
            sessionServiceFactory = { InMemorySessionService() },
            memoryServiceFactory = { InMemoryMemoryService() },
            onWarning = { message, _ -> warnings += message },
        )
    }

    @After
    fun tearDown() {
        if (::runtime.isInitialized) runtime.close()
        if (::client.isInitialized) client.close()
        if (::server.isInitialized) server.close()
        if (::semantic.isInitialized) runCatching { semantic.store.close() }
        if (::scope.isInitialized) scope.cancel()
        if (::db.isInitialized) db.close()
        WorkManagerTestInitHelper.closeWorkDatabase()
        app.noBackupFilesDir.resolve("semantic-search").deleteRecursively()
        if (::vaultDir.isInitialized) vaultDir.deleteRecursively()
        if (::secondVaultDir.isInitialized) secondVaultDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun multiToolAgentTurnRefreshesIndexAtMostOnce() = runBlocking {
        withTimeout(15_000) {
            val vault = vaults.requireCurrentVault()
            seedNotesWithSemanticIndex(vault, count = 10)

            server.enqueueToolCalls(
                listOf(
                    ToolCallSpec("call_1", AgentToolNames.SEARCH_NOTES, mapOf("query" to "architecture", "limit" to 5)),
                    ToolCallSpec("call_2", AgentToolNames.SEMANTIC_SEARCH, mapOf("query" to "architecture", "limit" to 4)),
                    ToolCallSpec("call_3", AgentToolNames.READ_NOTE, mapOf("path" to "note_00.md")),
                    ToolCallSpec("call_4", AgentToolNames.READ_NOTE, mapOf("path" to "note_01.md")),
                ),
            )
            server.enqueueTextResponse("Synthesized summary from architecture notes.")

            indexFiles.reset()
            semanticFiles.reset()
            executedSql.clear()

            val updates = mutableListOf<AgentRunUpdate>()
            runtime.run("Compare architecture notes", connection(), SONNET_MODEL, ThinkingEffort.OFF) {
                updates += it
            }

            val finishedTools = updates.filterIsInstance<AgentRunUpdate.ToolFinished>()
            assertEquals(
                listOf(
                    AgentToolNames.SEARCH_NOTES,
                    AgentToolNames.SEMANTIC_SEARCH,
                    AgentToolNames.READ_NOTE,
                    AgentToolNames.READ_NOTE,
                ),
                finishedTools.map { it.name },
            )
            assertTrue(finishedTools.none { it.failed })
            assertEquals(1, indexFiles.scanCalls.get())
            assertEquals(1, roomLoadListingCount())
            assertEquals(4, semanticFiles.readStableCalls.get())
            assertEquals(
                "Synthesized summary from architecture notes.",
                updates.filterIsInstance<AgentRunUpdate.Text>().joinToString("") { it.text },
            )
        }
    }

    @Test
    fun conversationalTurnWithNoToolsSkipsVaultScanAndListingLoad() = runBlocking {
        withTimeout(15_000) {
            val vault = vaults.requireCurrentVault()
            seedNotesWithSemanticIndex(vault, count = 5)

            server.enqueueTextResponse("Hello! I can help without scanning your vault.")

            indexFiles.reset()
            executedSql.clear()

            val updates = mutableListOf<AgentRunUpdate>()
            runtime.run("What is 2 + 2?", connection(), SONNET_MODEL, ThinkingEffort.OFF) {
                updates += it
            }

            assertEquals(0, indexFiles.scanCalls.get())
            assertEquals(0, roomLoadListingCount())
            assertEquals(
                "Hello! I can help without scanning your vault.",
                updates.filterIsInstance<AgentRunUpdate.Text>().joinToString("") { it.text },
            )
        }
    }

    @Test
    fun readNoteOnlyTurnSkipsVaultScanAndListingLoad() = runBlocking {
        withTimeout(15_000) {
            val vault = vaults.requireCurrentVault()
            seedNotesWithSemanticIndex(vault, count = 5)

            server.enqueueToolCalls(
                listOf(
                    ToolCallSpec("call_1", AgentToolNames.READ_NOTE, mapOf("path" to "note_00.md")),
                ),
            )
            server.enqueueTextResponse("Read note 0 directly.")

            indexFiles.reset()
            executedSql.clear()

            val updates = mutableListOf<AgentRunUpdate>()
            runtime.run("Read note_00.md", connection(), SONNET_MODEL, ThinkingEffort.OFF) {
                updates += it
            }

            val finishedTools = updates.filterIsInstance<AgentRunUpdate.ToolFinished>()
            assertEquals(listOf(AgentToolNames.READ_NOTE), finishedTools.map { it.name })
            assertTrue(finishedTools.none { it.failed })
            assertEquals(0, indexFiles.scanCalls.get())
            assertEquals(0, roomLoadListingCount())
            assertEquals(
                "Read note 0 directly.",
                updates.filterIsInstance<AgentRunUpdate.Text>().joinToString("") { it.text },
            )
        }
    }

    @Test
    fun multiToolTurnWithinCooldownSkipsVaultScanAndListingLoad() = runBlocking {
        withTimeout(15_000) {
            val vault = vaults.requireCurrentVault()
            seedNotesWithSemanticIndex(vault, count = 6)

            server.enqueueToolCalls(
                listOf(
                    ToolCallSpec("call_1", AgentToolNames.SEARCH_NOTES, mapOf("query" to "architecture", "limit" to 5)),
                    ToolCallSpec("call_2", AgentToolNames.SEMANTIC_SEARCH, mapOf("query" to "architecture", "limit" to 4)),
                ),
            )
            server.enqueueTextResponse("First stale search completed.")

            indexFiles.reset()
            executedSql.clear()

            runtime.run("Find architecture notes", connection(), SONNET_MODEL, ThinkingEffort.OFF) {}
            assertEquals(1, indexFiles.scanCalls.get())
            assertEquals(1, roomLoadListingCount())

            clockMillis.addAndGet(5_000L)
            indexFiles.reset()
            executedSql.clear()

            server.enqueueToolCalls(
                listOf(
                    ToolCallSpec("call_3", AgentToolNames.SEARCH_NOTES, mapOf("query" to "architecture", "limit" to 5)),
                    ToolCallSpec("call_4", AgentToolNames.SEMANTIC_SEARCH, mapOf("query" to "architecture", "limit" to 4)),
                ),
            )
            server.enqueueTextResponse("Warm cooldown search completed.")

            val warmUpdates = mutableListOf<AgentRunUpdate>()
            runtime.run("Search again", connection(), SONNET_MODEL, ThinkingEffort.OFF) {
                warmUpdates += it
            }

            val finishedTools = warmUpdates.filterIsInstance<AgentRunUpdate.ToolFinished>()
            assertEquals(listOf(AgentToolNames.SEARCH_NOTES, AgentToolNames.SEMANTIC_SEARCH), finishedTools.map { it.name })
            assertTrue(finishedTools.none { it.failed })
            assertEquals(0, indexFiles.scanCalls.get())
            assertEquals(0, roomLoadListingCount())
        }
    }

    @Test
    fun turnProceedsWhenTurnStartRefreshThrowsNonCancellationException() = runBlocking {
        withTimeout(15_000) {
            val vault = vaults.requireCurrentVault()
            seedNotesWithSemanticIndex(vault, count = 3)
            noteIndex.refresh()

            clockMillis.addAndGet(NoteIndex.DEFAULT_FRESHNESS_COOLDOWN_MILLIS + 1_000L)
            indexFiles.reset()
            warnings.clear()
            indexFiles.failNextScan = IOException("transient disk failure")

            server.enqueueToolCalls(
                listOf(
                    ToolCallSpec("call_1", AgentToolNames.SEARCH_NOTES, mapOf("query" to "architecture", "limit" to 3)),
                    ToolCallSpec("call_2", AgentToolNames.READ_NOTE, mapOf("path" to "note_00.md")),
                ),
            )
            server.enqueueTextResponse("Recovered using cached listing and direct read.")

            val updates = mutableListOf<AgentRunUpdate>()
            runtime.run("Summarize note 0", connection(), SONNET_MODEL, ThinkingEffort.OFF) {
                updates += it
            }

            val finishedTools = updates.filterIsInstance<AgentRunUpdate.ToolFinished>()
            assertEquals(2, finishedTools.size)
            assertTrue(finishedTools.none { it.failed })
            assertEquals(1, indexFiles.scanCalls.get())
            assertTrue(warnings.isNotEmpty())
            assertEquals(
                "Recovered using cached listing and direct read.",
                updates.filterIsInstance<AgentRunUpdate.Text>().joinToString("") { it.text },
            )
        }
    }

    @Test
    fun cancellationExceptionDuringSearchToolRefreshPropagates() = runBlocking {
        withTimeout(15_000) {
            val vault = vaults.requireCurrentVault()
            seedNotesWithSemanticIndex(vault, count = 2)

            indexFiles.reset()
            indexFiles.failNextScan = CancellationException("cancelled search refresh")

            server.enqueueToolCalls(
                listOf(
                    ToolCallSpec("call_1", AgentToolNames.SEARCH_NOTES, mapOf("query" to "architecture", "limit" to 3)),
                ),
            )

            try {
                runtime.run("Search architecture", connection(), SONNET_MODEL, ThinkingEffort.OFF) {}
                fail("Expected CancellationException to propagate")
            } catch (cancel: CancellationException) {
                assertEquals("cancelled search refresh", cancel.message)
            }
            assertEquals(1, indexFiles.scanCalls.get())
        }
    }

    @Test
    fun switchingVaultsInvalidatesFreshnessAndRefreshesOnFirstSearch() = runBlocking {
        withTimeout(15_000) {
            val vault = vaults.requireCurrentVault()
            seedNotesWithSemanticIndex(vault, count = 2)
            noteIndex.refresh()

            File(secondVaultDir, "second.md").writeText("# Second Vault Note\nUnique secondvaultterm content.")
            assertNull(vaults.connect(secondVaultDir))

            clockMillis.addAndGet(1_000L)
            indexFiles.reset()
            executedSql.clear()

            server.enqueueToolCalls(
                listOf(
                    ToolCallSpec("call_1", AgentToolNames.SEARCH_NOTES, mapOf("query" to "secondvaultterm", "limit" to 5)),
                ),
            )
            server.enqueueTextResponse("Found second vault note.")

            val updates = mutableListOf<AgentRunUpdate>()
            runtime.run("Find secondvaultterm", connection(), SONNET_MODEL, ThinkingEffort.OFF) {
                updates += it
            }

            val finished = updates.filterIsInstance<AgentRunUpdate.ToolFinished>()
            assertEquals(1, finished.size)
            assertFalse(finished.single().failed)
            assertTrue(finished.single().output.contains("second.md"))
            assertEquals(1, indexFiles.scanCalls.get())
            assertEquals(1, roomLoadListingCount())
        }
    }

    @Test
    fun readNoteToolRejectsTraversalHiddenMissingUnreadableAndVaultSwitchWithoutRefresh() = runBlocking {
        val vault = vaults.requireCurrentVault()
        val validFile = File(vaultDir, "alpha.md")
        validFile.writeText("# Alpha Title\nBody text with #zeta #alpha tags.")
        val hiddenDir = File(vaultDir, ".looma").apply { mkdirs() }
        File(hiddenDir, "secret.md").writeText("# Secret\nDo not read.")
        File(vaultDir, ".hidden.md").writeText("# Hidden\nDo not read.")
        val oversized = File(vaultDir, "huge.md")
        oversized.writeBytes(ByteArray((MAX_MARKDOWN_BYTES + 16).toInt()) { 'a'.code.toByte() })

        val readTool = loomaAgentTools(
            vaultId = vault.id,
            notes = noteStore,
            vaults = vaults,
            search = gateway,
        ).first { it.name == AgentToolNames.READ_NOTE }
        val toolContext = dummyToolContext(vault)

        indexFiles.reset()
        executedSql.clear()

        val valid = readTool.run(toolContext, mapOf("path" to "alpha.md")) as Map<*, *>
        assertEquals("alpha.md", valid["path"])
        assertEquals("Alpha Title", valid["title"])
        assertEquals(listOf("alpha", "zeta"), valid["tags"])
        assertEquals(false, valid["truncated"])

        val traversal = readTool.run(toolContext, mapOf("path" to "../secret.md")) as Map<*, *>
        assertEquals("invalid_path", traversal["error"])

        val nestedTraversal = readTool.run(toolContext, mapOf("path" to "dir/../../secret.md")) as Map<*, *>
        assertEquals("invalid_path", nestedTraversal["error"])

        val hiddenFolder = readTool.run(toolContext, mapOf("path" to ".looma/secret.md")) as Map<*, *>
        assertEquals("invalid_path", hiddenFolder["error"])

        val hiddenFile = readTool.run(toolContext, mapOf("path" to ".hidden.md")) as Map<*, *>
        assertEquals("invalid_path", hiddenFile["error"])

        val missing = readTool.run(toolContext, mapOf("path" to "missing.md")) as Map<*, *>
        assertEquals("note_not_found", missing["error"])

        val unreadable = readTool.run(toolContext, mapOf("path" to "huge.md")) as Map<*, *>
        assertEquals("note_unreadable", unreadable["error"])

        assertNull(vaults.connect(secondVaultDir))
        val switched = readTool.run(toolContext, mapOf("path" to "alpha.md")) as Map<*, *>
        assertEquals("vault_changed", switched["error"])

        assertEquals(0, indexFiles.scanCalls.get())
        assertEquals(0, roomLoadListingCount())
    }

    @Test
    fun noteSearchGatewayUsesCacheFirstAndRefreshesOnlyWhenMissing() = runBlocking {
        val vault = vaults.requireCurrentVault()
        seedNotesWithSemanticIndex(vault, count = 2)

        indexFiles.reset()
        executedSql.clear()

        val coldOutcome = gateway.keyword("architecture", 5)
        assertTrue(coldOutcome is NoteSearchOutcome.Found)
        assertEquals(2, (coldOutcome as NoteSearchOutcome.Found).hits.size)
        assertEquals(1, indexFiles.scanCalls.get())
        assertEquals(2, roomLoadListingCount())

        indexFiles.reset()
        executedSql.clear()

        val warmOutcome = gateway.keyword("architecture", 5)
        assertTrue(warmOutcome is NoteSearchOutcome.Found)
        assertEquals(2, (warmOutcome as NoteSearchOutcome.Found).hits.size)
        assertEquals(0, indexFiles.scanCalls.get())
        assertEquals(0, roomLoadListingCount())

        val freshIndex = NoteIndex(indexStore, indexFiles, vaults, noteStore, scope)
        val freshGateway = NoteSearchGateway(vaults, freshIndex, KeywordSearcher(vaults, NoteFiles()), semantic)

        indexFiles.reset()
        executedSql.clear()

        val cachedOutcome = freshGateway.keyword("architecture", 5)
        assertTrue(cachedOutcome is NoteSearchOutcome.Found)
        assertEquals(2, (cachedOutcome as NoteSearchOutcome.Found).hits.size)
        assertEquals(0, indexFiles.scanCalls.get())
        assertEquals(1, roomLoadListingCount())
    }

    private suspend fun seedNotesWithSemanticIndex(vault: Vault, count: Int) {
        for (i in 0 until count) {
            val fileName = "note_%02d.md".format(i)
            val content = "# Note $i\nArchitecture overview for note $i with #design."
            val file = File(vaultDir, fileName)
            file.writeText(content)
            val id = NoteId(vault.id, NotePath(fileName))
            val rev = NoteRevision.of(content.toByteArray(Charsets.UTF_8)) as NoteRevision.Known
            val fp = FileFingerprint(file.length(), file.lastModified())
            val chunks = semanticChunks(content)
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
        semantic.store.complete(vault.id)
        semantic.store.markInitialized(vault.id)
    }

    private fun roomLoadListingCount(): Int = executedSql.count { sql ->
        sql.trimStart().startsWith("SELECT", ignoreCase = true) &&
            sql.contains("indexed_note", ignoreCase = true)
    }

    private fun dummyToolContext(vault: Vault): ToolContext = ToolContext(
        InvocationContext(
            session = Session(SessionKey("looma_test", vault.id.value, "test-turn")),
            runConfig = RunConfig(),
            agent = object : BaseAgent("test_agent", "test") {
                override fun runAsyncImpl(context: InvocationContext): Flow<Event> = emptyFlow()
            },
        ),
    )

    private fun connection(): ProviderConnection = ProviderConnection(
        id = "test-anthropic",
        name = "Test Anthropic",
        preset = ProviderPreset.ANTHROPIC,
        protocol = ProviderProtocol.ANTHROPIC_MESSAGES,
        baseUrl = server.baseUrl,
        apiKey = "test-key",
    )

    private fun unitVector(index: Int): FloatArray = FloatArray(EmbeddingGemma.DIMENSIONS).apply {
        this[index] = 1f
    }

    private class ControllableNoteFiles : NoteFiles() {
        val scanCalls = AtomicInteger(0)
        val readStableCalls = AtomicInteger(0)
        @Volatile var failNextScan: Throwable? = null

        fun reset() {
            scanCalls.set(0)
            readStableCalls.set(0)
            failNextScan = null
        }

        override suspend fun scan(vault: Vault): VaultTree {
            scanCalls.incrementAndGet()
            val error = failNextScan
            if (error != null) {
                failNextScan = null
                throw error
            }
            return super.scan(vault)
        }

        override suspend fun readStable(vault: Vault, path: NotePath, expected: FileFingerprint): StableRead {
            readStableCalls.incrementAndGet()
            return super.readStable(vault, path, expected)
        }
    }

    private data class ToolCallSpec(
        val id: String,
        val name: String,
        val input: Map<String, Any?>,
    )

    private class ScriptedToolAnthropicServer : AutoCloseable {
        private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        private val closed = AtomicBoolean(false)
        private val responses = ArrayDeque<String>()
        val baseUrl: String = "http://localhost:${socket.localPort}"

        private val worker = Thread {
            while (!closed.get()) {
                val connection = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                connection.use { client ->
                    try {
                        handle(client)
                    } catch (_: IOException) {
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        fun enqueueToolCalls(calls: List<ToolCallSpec>) {
            responses.addLast(toolUseSseResponse(calls))
        }

        fun enqueueTextResponse(text: String) {
            responses.addLast(textSseResponse(text))
        }

        private fun handle(connection: Socket) {
            readRequest(connection.getInputStream()) ?: return
            val responseBody = if (responses.isNotEmpty()) responses.removeFirst() else textSseResponse("done")
            val payload = responseBody.toByteArray(Charsets.UTF_8)
            val head = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: text/event-stream\r\n")
                append("Content-Length: ${payload.size}\r\n")
                append("Connection: close\r\n")
                append("\r\n")
            }.toByteArray(Charsets.UTF_8)
            val output = connection.getOutputStream()
            output.write(head)
            output.write(payload)
            output.flush()
        }

        private fun toolUseSseResponse(calls: List<ToolCallSpec>): String = buildString {
            fun frame(event: String, data: JSONObject) {
                append("event: ").append(event).append('\n')
                append("data: ").append(data).append('\n')
                append('\n')
            }
            calls.forEachIndexed { index, call ->
                frame(
                    "content_block_start",
                    JSONObject()
                        .put("type", "content_block_start")
                        .put("index", index)
                        .put(
                            "content_block",
                            JSONObject()
                                .put("type", "tool_use")
                                .put("id", call.id)
                                .put("name", call.name)
                                .put("input", JSONObject()),
                        ),
                )
                frame(
                    "content_block_delta",
                    JSONObject()
                        .put("type", "content_block_delta")
                        .put("index", index)
                        .put(
                            "delta",
                            JSONObject()
                                .put("type", "input_json_delta")
                                .put("partial_json", JSONObject(call.input).toString()),
                        ),
                )
                frame(
                    "content_block_stop",
                    JSONObject().put("type", "content_block_stop").put("index", index),
                )
            }
            frame(
                "message_delta",
                JSONObject()
                    .put("type", "message_delta")
                    .put("delta", JSONObject().put("stop_reason", "tool_use").put("stop_sequence", JSONObject.NULL))
                    .put("usage", JSONObject().put("output_tokens", 10)),
            )
            frame("message_stop", JSONObject().put("type", "message_stop"))
        }

        private fun textSseResponse(text: String): String = buildString {
            fun frame(event: String, data: JSONObject) {
                append("event: ").append(event).append('\n')
                append("data: ").append(data).append('\n')
                append('\n')
            }
            frame(
                "content_block_start",
                JSONObject()
                    .put("type", "content_block_start")
                    .put("index", 0)
                    .put("content_block", JSONObject().put("type", "text").put("text", "")),
            )
            frame(
                "content_block_delta",
                JSONObject()
                    .put("type", "content_block_delta")
                    .put("index", 0)
                    .put("delta", JSONObject().put("type", "text_delta").put("text", text)),
            )
            frame(
                "content_block_stop",
                JSONObject().put("type", "content_block_stop").put("index", 0),
            )
            frame(
                "message_delta",
                JSONObject()
                    .put("type", "message_delta")
                    .put("delta", JSONObject().put("stop_reason", "end_turn").put("stop_sequence", JSONObject.NULL))
                    .put("usage", JSONObject().put("output_tokens", 5)),
            )
            frame("message_stop", JSONObject().put("type", "message_stop"))
        }

        private fun readRequest(input: InputStream): String? {
            val header = ByteArrayOutputStream()
            var matched = 0
            while (true) {
                val b = input.read()
                if (b == -1) return null
                header.write(b)
                matched = when {
                    b == '\r'.code -> if (matched == 0 || matched == 2) matched + 1 else 1
                    b == '\n'.code -> if (matched == 1 || matched == 3) matched + 1 else 0
                    else -> 0
                }
                if (matched == 4) break
            }
            val lines = String(header.toByteArray(), Charsets.UTF_8).split("\r\n")
            val headers = lines.drop(1).filter { it.contains(':') }.associate { line ->
                val separator = line.indexOf(':')
                line.substring(0, separator).trim().lowercase() to line.substring(separator + 1).trim()
            }
            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            if (contentLength > 0) {
                val bytes = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val count = input.read(bytes, read, contentLength - read)
                    if (count <= 0) break
                    read += count
                }
                return String(bytes, 0, read, Charsets.UTF_8)
            }
            return ""
        }

        override fun close() {
            closed.set(true)
            runCatching { socket.close() }
            runCatching { worker.join(2_000) }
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

    private companion object {
        const val SONNET_MODEL = "claude-sonnet-4-20250514"
    }
}

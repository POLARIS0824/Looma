package com.example.looma.feature.agent.ui

import android.app.Application
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.AgentRunUpdate
import com.example.looma.feature.agent.data.AgentRuntime
import com.example.looma.feature.agent.data.local.LocalModelEngineManager
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.AgentMessage
import com.example.looma.feature.agent.domain.AgentMessageRole
import com.example.looma.feature.agent.domain.AgentModelChoice
import com.example.looma.feature.agent.domain.AgentSessionSummary
import com.example.looma.feature.agent.domain.AgentSkillInfo
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import io.ktor.client.HttpClient
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AgentViewModelStreamingTest {
    private lateinit var app: Application
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var vaults: VaultRepository
    private lateinit var noteStore: NoteStore
    private lateinit var client: HttpClient
    private lateinit var localRepo: LocalModelRepository
    private lateinit var localEngine: LocalModelEngineManager
    private lateinit var repository: AgentProviderRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        db = Room.inMemoryDatabaseBuilder(app, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-agent-stream-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        vaults = VaultRepository(app, VaultStorageAccess(app), scope)
        runBlocking {
            assertNull(vaults.connect(vaultDir))
        }
        val files = NoteFiles()
        val indexStore = IndexStore(db, files)
        noteStore = NoteStore(vaults, indexStore)
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        localRepo = LocalModelRepository(app, scope)
        localEngine = LocalModelEngineManager(app, LocalModelSession { false }, localRepo)
        client = createLoomaHttpClient()
        repository = AgentProviderRepository(
            store = AgentProviderStore(app),
            client = ProviderCatalogClient(client),
        )
        runBlocking {
            withTimeout(5_000) {
                repository.loaded.first { it }
            }
            val connection = ProviderConnection(
                id = "test-conn",
                name = "Test Provider",
                preset = ProviderPreset.OPENAI,
                protocol = ProviderProtocol.OPENAI_CHAT,
                baseUrl = "https://example.com/v1",
                apiKey = "",
                models = listOf(ProviderModel(id = "gpt-test", enabled = true)),
            )
            repository.saveConnection(connection)
            repository.selectModel(
                AgentModelChoice(
                    connectionId = connection.id,
                    modelId = "gpt-test",
                    effort = ThinkingEffort.OFF,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        if (::client.isInitialized) client.close()
        if (::scope.isInitialized) scope.cancel()
        if (::db.isInitialized) db.close()
        if (::vaultDir.isInitialized) vaultDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun `buffered chunk flushing emits far fewer uiState updates and preserves exact text and thinking`() = runBlocking {
        val thinkingChunks = List(100) { "thought-$it " }
        val textChunks = List(200) { "token-$it " }
        val expectedThinking = thinkingChunks.joinToString("")
        val expectedText = textChunks.joinToString("")

        val runtime = FakeAgentRuntime { onUpdate ->
            for (chunk in thinkingChunks) {
                onUpdate(AgentRunUpdate.Thinking(chunk))
            }
            for (chunk in textChunks) {
                onUpdate(AgentRunUpdate.Text(chunk))
            }
            "session-complete"
        }
        val vm = createViewModel(runtime)
        awaitReady(vm)

        val emissions = AtomicInteger(0)
        val collector = launch(Dispatchers.Default) {
            vm.uiState.collect { emissions.incrementAndGet() }
        }
        try {
            vm.send("Explain incremental parsing")
            awaitRunFinished(vm)

            val assistant = vm.uiState.value.messages.last { it.role == AgentMessageRole.ASSISTANT }
            assertEquals(expectedText, assistant.text)
            assertEquals(expectedThinking, assistant.thinking)
            assertNull(assistant.failure)
            assertFalse(assistant.cancelled)
            assertEquals("session-complete", vm.uiState.value.currentSessionId)
            assertTrue(
                "Expected far fewer state emissions than 300 incoming chunks, got ${emissions.get()}",
                emissions.get() < 30,
            )
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `cancellation flushes buffered text and thinking immediately`() = runBlocking {
        val chunksEmitted = CompletableDeferred<Unit>()
        val runtime = FakeAgentRuntime { onUpdate ->
            onUpdate(AgentRunUpdate.Thinking("plan-a "))
            onUpdate(AgentRunUpdate.Thinking("plan-b"))
            onUpdate(AgentRunUpdate.Text("partial-1 "))
            onUpdate(AgentRunUpdate.Text("partial-2"))
            chunksEmitted.complete(Unit)
            awaitCancellation()
        }
        val vm = createViewModel(runtime)
        awaitReady(vm)

        vm.send("Long answer")
        withTimeout(5_000) { chunksEmitted.await() }
        vm.cancelResponse()
        awaitRunFinished(vm)

        val assistant = vm.uiState.value.messages.last { it.role == AgentMessageRole.ASSISTANT }
        assertTrue(assistant.cancelled)
        assertEquals("partial-1 partial-2", assistant.text)
        assertEquals("plan-a plan-b", assistant.thinking)
    }

    @Test
    fun `error flushes buffered text and thinking immediately`() = runBlocking {
        val runtime = FakeAgentRuntime { onUpdate ->
            onUpdate(AgentRunUpdate.Thinking("before-error-thought"))
            onUpdate(AgentRunUpdate.Text("before-error-text"))
            throw IOException("network dropped")
        }
        val vm = createViewModel(runtime)
        awaitReady(vm)

        vm.send("Trigger network failure")
        awaitRunFinished(vm)

        val assistant = vm.uiState.value.messages.last { it.role == AgentMessageRole.ASSISTANT }
        assertEquals(AgentFailure.NETWORK, assistant.failure)
        assertEquals("before-error-text", assistant.text)
        assertEquals("before-error-thought", assistant.thinking)
    }

    @Test
    fun `tool events flush pending buffered text and thinking immediately`() = runBlocking {
        val toolStartedObserved = CompletableDeferred<Unit>()
        val proceedAfterTool = CompletableDeferred<Unit>()
        val runtime = FakeAgentRuntime { onUpdate ->
            onUpdate(AgentRunUpdate.Thinking("searching notes"))
            onUpdate(AgentRunUpdate.Text("Checking... "))
            onUpdate(AgentRunUpdate.ToolStarted(id = "call-1", name = "search_notes", argumentsJson = "{}"))
            toolStartedObserved.complete(Unit)
            proceedAfterTool.await()
            onUpdate(AgentRunUpdate.ToolFinished(id = "call-1", name = "search_notes", output = "ok", failed = false))
            onUpdate(AgentRunUpdate.Text("Done."))
            "session-tool"
        }
        val vm = createViewModel(runtime, flushIntervalMs = 5_000L)
        awaitReady(vm)

        vm.send("Search my notes")
        withTimeout(5_000) { toolStartedObserved.await() }

        val duringTool = vm.uiState.value.messages.last { it.role == AgentMessageRole.ASSISTANT }
        assertEquals("Checking... ", duringTool.text)
        assertEquals("searching notes", duringTool.thinking)
        assertEquals(1, duringTool.tools.size)
        assertTrue(duringTool.tools.single().isRunning)

        proceedAfterTool.complete(Unit)
        awaitRunFinished(vm)

        val finalMessage = vm.uiState.value.messages.last { it.role == AgentMessageRole.ASSISTANT }
        assertEquals("Checking... Done.", finalMessage.text)
        assertEquals("searching notes", finalMessage.thinking)
        assertNotNull(finalMessage.tools.single().output)
        assertFalse(finalMessage.tools.single().isRunning)
    }

    private fun createViewModel(
        runtime: AgentRuntime,
        flushIntervalMs: Long = AgentViewModel.STREAM_FLUSH_INTERVAL_MS,
    ): AgentViewModel = AgentViewModel(
        context = app,
        repository = repository,
        localModels = localRepo,
        localEngine = localEngine,
        runtime = runtime,
        vaults = vaults,
        notes = noteStore,
        flushIntervalMs = flushIntervalMs,
    )

    private suspend fun awaitReady(vm: AgentViewModel) {
        withTimeout(5_000) {
            vm.uiState.first { it.loaded && it.selection != null }
        }
    }

    private suspend fun awaitRunFinished(vm: AgentViewModel) {
        withTimeout(5_000) {
            vm.uiState.first { !it.running && it.messages.any { m -> m.role == AgentMessageRole.ASSISTANT } }
        }
    }

    private class FakeAgentRuntime(
        private val onRun: suspend (onUpdate: (AgentRunUpdate) -> Unit) -> String,
    ) : AgentRuntime {
        override suspend fun run(
            prompt: String,
            connection: ProviderConnection?,
            modelId: String,
            effort: ThinkingEffort,
            onUpdate: (AgentRunUpdate) -> Unit,
        ): String = onRun(onUpdate)

        override suspend fun listSessions(vaultId: VaultId): List<AgentSessionSummary> = emptyList()

        override suspend fun loadSession(vaultId: VaultId, sessionId: String): List<AgentMessage> = emptyList()

        override suspend fun deleteSession(vaultId: VaultId, sessionId: String) = Unit

        override suspend fun listSkills(vault: Vault?): List<AgentSkillInfo> = emptyList()

        override fun cancelActiveLocal() = Unit

        override fun reset() = Unit

        override fun close() = Unit
    }
}

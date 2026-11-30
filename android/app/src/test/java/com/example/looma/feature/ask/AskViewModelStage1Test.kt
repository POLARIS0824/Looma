package com.example.looma.feature.ask

import com.example.looma.data.assistant.AnswerModel
import com.example.looma.data.assistant.AnswerModels
import com.example.looma.data.assistant.GenerationMeta
import com.example.looma.data.assistant.InferenceOrigin
import com.example.looma.data.assistant.InferenceRoute
import com.example.looma.data.assistant.LlmBackendProvider
import com.example.looma.data.assistant.ModelChoice
import com.example.looma.data.assistant.ModelSource
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.history.AskConversationSummary
import com.example.looma.data.assistant.history.AskHistoryRepository
import com.example.looma.data.assistant.history.StoredChatMessage
import com.example.looma.data.assistant.history.StoredToolCall
import com.example.looma.data.assistant.runtime.AgentEvent
import com.example.looma.data.assistant.runtime.AgentRequest
import com.example.looma.data.assistant.runtime.AgentResponse
import com.example.looma.data.assistant.runtime.AgentRuntimeExecutor
import com.example.looma.data.assistant.runtime.AgentStep
import com.example.looma.data.assistant.runtime.LlmGenerateRequest
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmResult
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import com.example.looma.data.assistant.runtime.LlmStreamChunk
import com.example.looma.data.assistant.sessions.CompactionResult
import com.example.looma.data.assistant.sessions.ContextCompactor
import com.example.looma.data.assistant.sessions.ContextUsage
import com.example.looma.data.assistant.sessions.DefaultLlmSessionManager
import com.example.looma.data.assistant.sessions.LlmSessionManager
import com.example.looma.data.assistant.toLlmMetadata
import com.example.looma.data.assistant.tools.ToolsProvider
import com.example.looma.data.settings.AppSettings
import com.example.looma.domain.model.Note
import com.example.looma.domain.model.NoteId
import com.example.looma.domain.model.NotePath
import com.example.looma.domain.model.Vault
import com.example.looma.domain.model.VaultId
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AskViewModelStage1Test {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val vault = Vault(VaultId("vault-1"), "Notes", "/tmp/notes")

    private lateinit var historyRepo: FakeAskHistoryRepository
    private lateinit var sessionManager: FakeLlmSessionManager
    private lateinit var executor: FakeAgentRuntimeExecutor

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        historyRepo = FakeAskHistoryRepository()
        sessionManager = FakeLlmSessionManager()
        executor = FakeAgentRuntimeExecutor(sessionManager)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `retry rebuilds session history without duplicating retried user message`() = runTest {
        val viewModel = createViewModel()
        executor.nextResponseText = "First answer"
        viewModel.ask("First question")

        executor.nextResponseText = "Second answer"
        viewModel.ask("Second question")

        executor.nextResponseText = "Retried second answer"
        viewModel.retry()

        assertEquals(1, sessionManager.replaceHistoryCalls.size)
        assertEquals(
            listOf(
                LlmMessage(LlmRole.User, "First question"),
                LlmMessage(LlmRole.Model, "First answer"),
            ),
            sessionManager.replaceHistoryCalls.single(),
        )
        assertEquals("Retried second answer", viewModel.state.value.messages.last().text)
    }

    @Test
    fun `loadConversation restores saved modelId into choice`() = runTest {
        val modelA = AnswerModel("model-a", ModelSource.Local, ThinkingEffort.entries, ThinkingEffort.Low)
        val modelB = AnswerModel("model-b", ModelSource.Api, ThinkingEffort.entries, ThinkingEffort.Medium)
        val viewModel = createViewModel(modelsList = listOf(modelA, modelB))

        historyRepo.saveConversation(
            summary = AskConversationSummary(
                id = "conv-b",
                vaultId = vault.id.value,
                title = "Saved with B",
                createdAt = 10L,
                updatedAt = 20L,
                modelId = "model-b",
            ),
            messages = listOf(
                StoredChatMessage("m1", "User", "Hello", "", null, null, null, 10L),
                StoredChatMessage("m2", "Assistant", "World", "", null, null, null, 11L),
            ),
        )

        viewModel.loadConversation("conv-b")

        assertEquals("model-b", viewModel.state.value.choice?.model?.id)
    }

    @Test
    fun `prepareSelectedModel surfaces AskIssue Run when prepare fails`() = runTest {
        val viewModel = createViewModel(prepareResult = Result.failure(IllegalStateException("download failed")))

        viewModel.prepareSelectedModel()

        assertEquals(AskIssue.Run, viewModel.state.value.issue)
    }

    @Test
    fun `fallbackUsed metadata survives conversation persistence and reload`() = runTest {
        val viewModel = createViewModel()
        executor.nextMetadata = GenerationMeta(InferenceOrigin.Cloud, fallbackUsed = true)
        executor.nextResponseText = "Cloud fallback answer"

        viewModel.ask("Question")
        val convId = viewModel.state.value.conversationId!!
        val stored = historyRepo.loadMessages(convId)
        assertTrue(stored[1].fallbackUsed)

        val reloadedViewModel = createViewModel()
        reloadedViewModel.loadConversation(convId)
        assertEquals(true, reloadedViewModel.state.value.messages[1].meta?.fallbackUsed)
    }

    @Test
    fun `loadConversation does not let stale suspended load overwrite newer loadConversation`() = runTest {
        val viewModel = createViewModel()
        historyRepo.saveConversation(
            summary = AskConversationSummary("conv-a", vault.id.value, "Conv A", 10L, 10L, modelId = null),
            messages = listOf(
                StoredChatMessage("a1", "User", "Question A", "", null, null, null, 10L),
                StoredChatMessage("a2", "Assistant", "Answer A", "", null, null, null, 11L),
            ),
        )
        historyRepo.saveConversation(
            summary = AskConversationSummary("conv-b", vault.id.value, "Conv B", 20L, 20L, modelId = null),
            messages = listOf(
                StoredChatMessage("b1", "User", "Question B", "", null, null, null, 20L),
                StoredChatMessage("b2", "Assistant", "Answer B", "", null, null, null, 21L),
            ),
        )
        val gateA = CompletableDeferred<Unit>()
        historyRepo.loadGates["conv-a"] = gateA

        viewModel.loadConversation("conv-a")
        viewModel.loadConversation("conv-b")
        assertEquals("conv-b", viewModel.state.value.conversationId)

        gateA.complete(Unit)

        assertEquals("conv-b", viewModel.state.value.conversationId)
        assertEquals(listOf("Question B", "Answer B"), viewModel.state.value.messages.map { it.text })
        assertEquals(
            listOf(
                LlmMessage(LlmRole.User, "Question B"),
                LlmMessage(LlmRole.Model, "Answer B"),
            ),
            sessionManager.messages,
        )
    }

    @Test
    fun `loadConversation does not overwrite active conversation started by ask while loading`() = runTest {
        val viewModel = createViewModel()
        historyRepo.saveConversation(
            summary = AskConversationSummary("conv-a", vault.id.value, "Conv A", 10L, 10L, modelId = null),
            messages = listOf(
                StoredChatMessage("a1", "User", "Question A", "", null, null, null, 10L),
                StoredChatMessage("a2", "Assistant", "Answer A", "", null, null, null, 11L),
            ),
        )
        val gateA = CompletableDeferred<Unit>()
        historyRepo.loadGates["conv-a"] = gateA

        viewModel.loadConversation("conv-a")
        executor.nextResponseText = "Active answer"
        viewModel.ask("Active question")
        val activeConvId = viewModel.state.value.conversationId!!

        gateA.complete(Unit)

        assertEquals(activeConvId, viewModel.state.value.conversationId)
        assertEquals(
            listOf("Active question", "Active answer"),
            viewModel.state.value.messages.map { it.text },
        )
    }

    @Test
    fun `cancel mid-stream keeps UI persisted messages and sessionManager messages consistent`() = runTest {
        val realSessionManager = DefaultLlmSessionManager()
        val streamGate = CompletableDeferred<Unit>()
        val streamingBackend = object : LlmRuntimeBackend {
            override val modelId: String = "streaming-model"
            override val contextBudgetChars: Int = 8000
            override val maxContextTokens: Int = 4096

            override suspend fun generate(request: LlmGenerateRequest): LlmResult<com.example.looma.data.assistant.runtime.LlmGenerateResponse> =
                LlmResult.Success(com.example.looma.data.assistant.runtime.LlmGenerateResponse())

            override fun generateStream(request: LlmGenerateRequest): Flow<LlmResult<LlmStreamChunk>> = flow {
                emit(LlmResult.Success(LlmStreamChunk(text = "Partial answer", done = false)))
                streamGate.await()
                emit(LlmResult.Success(LlmStreamChunk(done = true)))
            }
        }
        val streamingExecutor = object : AgentRuntimeExecutor {
            override val sessionManager: LlmSessionManager = realSessionManager

            override suspend fun execute(
                backend: LlmRuntimeBackend,
                request: AgentRequest,
                tools: ToolsProvider?,
                onStep: (AgentStep) -> Unit,
            ): LlmResult<AgentResponse> = LlmResult.Success(AgentResponse(""))

            override fun executeStream(
                backend: LlmRuntimeBackend,
                request: AgentRequest,
                tools: ToolsProvider?,
            ): Flow<AgentEvent> = flow {
                emit(AgentEvent.LoopInitiated)
                sessionManager.ensureSession(backend, request.systemInstruction)
                val fullText = StringBuilder()
                sessionManager.generateStream(
                    prompt = request.question,
                    thinkingEffort = request.thinkingEffort,
                ).collect { result ->
                    if (result is LlmResult.Success && result.value.text.isNotEmpty()) {
                        fullText.append(result.value.text)
                        emit(AgentEvent.StreamToken(result.value.text))
                    }
                }
                emit(AgentEvent.LoopTerminated(AgentResponse(fullText.toString())))
            }

            override suspend fun compactContext(): CompactionResult = CompactionResult(compacted = false)
            override suspend fun interrupt() {
                sessionManager.stopResponse()
            }
            override suspend fun resetSession() {
                sessionManager.resetSession()
            }
            override suspend fun cleanUp() = Unit
        }
        val viewModel = createViewModel(
            customExecutor = streamingExecutor,
            customBackend = streamingBackend,
        )

        viewModel.ask("Question")
        assertEquals(listOf("Question", "Partial answer"), viewModel.state.value.messages.map { it.text })

        viewModel.cancel()
        assertEquals(AskPhase.Idle, viewModel.state.value.phase)

        val convId = viewModel.state.value.conversationId
        val persisted = if (convId != null) historyRepo.loadMessages(convId) else emptyList()
        assertEquals(
            "UI messages and sessionManager.messages diverged after cancel()",
            viewModel.state.value.messages.size,
            realSessionManager.messages.size,
        )
        assertEquals(
            "Persisted messages and sessionManager.messages diverged after cancel()",
            persisted.size,
            realSessionManager.messages.size,
        )
    }

    @Test
    fun `loadConversation and retry preserve toolCalls in sessionManager history`() = runTest {
        val viewModel = createViewModel()
        historyRepo.saveConversation(
            summary = AskConversationSummary("conv-tools", vault.id.value, "Tools", 10L, 10L, modelId = null),
            messages = listOf(
                StoredChatMessage("m1", "User", "Check budget", "", null, null, null, 10L),
                StoredChatMessage(
                    id = "m2",
                    role = "Assistant",
                    text = "Budget is 100.",
                    thinking = "",
                    origin = null,
                    errorCode = null,
                    savedNotePath = null,
                    createdAt = 11L,
                    toolCalls = listOf(
                        StoredToolCall(
                            id = "tc-1",
                            toolName = "search_vault",
                            argumentsJson = """{"query":"budget"}""",
                            output = "budget.md: 100",
                            isError = false,
                        ),
                    ),
                ),
            ),
        )

        viewModel.loadConversation("conv-tools")
        assertTrue(
            "Expected tool name to be preserved in sessionManager.messages after loadConversation",
            sessionManager.messages.any { it.content.contains("search_vault") },
        )
        assertTrue(
            "Expected tool output to be preserved in sessionManager.messages after loadConversation",
            sessionManager.messages.any { it.content.contains("budget.md: 100") },
        )

        executor.nextResponseText = "Follow-up answer"
        viewModel.ask("Follow up")
        executor.nextResponseText = "Retried follow-up"
        viewModel.retry()

        val retriedHistory = sessionManager.replaceHistoryCalls.last()
        assertTrue(
            "Expected tool name to be preserved in sessionManager history after retry()",
            retriedHistory.any { it.content.contains("search_vault") },
        )
        assertTrue(
            "Expected tool output to be preserved in sessionManager history after retry()",
            retriedHistory.any { it.content.contains("budget.md: 100") },
        )
    }

    private fun createViewModel(
        modelsList: List<AnswerModel> = listOf(
            AnswerModel("test-model", ModelSource.Local, ThinkingEffort.entries, ThinkingEffort.Low),
        ),
        prepareResult: Result<Unit> = Result.success(Unit),
        customExecutor: AgentRuntimeExecutor = executor,
        customBackend: LlmRuntimeBackend? = null,
    ): AskViewModel {
        val provider = object : LlmBackendProvider {
            override val models: StateFlow<List<AnswerModel>> = MutableStateFlow(modelsList)
            override fun backend(model: AnswerModel, route: InferenceRoute?): LlmRuntimeBackend =
                customBackend ?: FakeLlmRuntimeBackend(model.id)
            override suspend fun prepare(model: AnswerModel): Result<Unit> = prepareResult
        }
        return AskViewModel(
            vault = vault,
            executor = customExecutor,
            tools = ToolsProvider { emptyList() },
            models = AnswerModels(listOf(provider)),
            noteSaver = AskNoteSaver { v, title, content ->
                Note(
                    id = NoteId(v.id, NotePath("$title.md")),
                    title = title,
                    content = content,
                    modifiedAt = Instant.EPOCH,
                )
            },
            modelSettings = object : AskModelSettings {
                override val settings: Flow<AppSettings> = flowOf(AppSettings())
                override suspend fun setAskModel(choice: ModelChoice) = Unit
            },
            history = historyRepo,
        )
    }

    private class FakeAskHistoryRepository : AskHistoryRepository {
        private val summaries = MutableStateFlow<List<AskConversationSummary>>(emptyList())
        private val messagesByConversation = mutableMapOf<String, List<StoredChatMessage>>()
        val loadGates = mutableMapOf<String, CompletableDeferred<Unit>>()

        override fun conversations(vaultId: String): Flow<List<AskConversationSummary>> =
            summaries.map { list -> list.filter { it.vaultId == vaultId } }

        override suspend fun loadMessages(conversationId: String): List<StoredChatMessage> {
            loadGates[conversationId]?.await()
            return messagesByConversation[conversationId].orEmpty()
        }

        override suspend fun saveConversation(
            summary: AskConversationSummary,
            messages: List<StoredChatMessage>,
        ) {
            messagesByConversation[summary.id] = messages
            summaries.value = summaries.value.filterNot { it.id == summary.id } + summary
        }

        override suspend fun deleteConversation(conversationId: String) {
            messagesByConversation.remove(conversationId)
            summaries.value = summaries.value.filterNot { it.id == conversationId }
        }
    }

    private class FakeLlmSessionManager : LlmSessionManager {
        override var backend: LlmRuntimeBackend? = null
        override var systemInstruction: String? = null
        private val currentMessages = mutableListOf<LlmMessage>()
        override val messages: List<LlmMessage> get() = currentMessages.toList()
        override val supportsNativeToolCalling: Boolean = false

        val replaceHistoryCalls = mutableListOf<List<LlmMessage>>()

        override suspend fun createSession(backend: LlmRuntimeBackend, systemInstruction: String?) {
            this.backend = backend
            this.systemInstruction = systemInstruction
            currentMessages.clear()
        }

        override suspend fun ensureSession(backend: LlmRuntimeBackend, systemInstruction: String?) {
            if (this.backend == null) createSession(backend, systemInstruction)
        }

        override suspend fun resetSession() {
            currentMessages.clear()
        }

        override suspend fun replaceHistory(messages: List<LlmMessage>) {
            replaceHistoryCalls.add(messages)
            currentMessages.clear()
            currentMessages.addAll(messages)
        }

        override fun estimateTokens(): Int = 0
        override fun contextUsage(): ContextUsage? = null
        override suspend fun compactIfNeeded(compactor: ContextCompactor): CompactionResult =
            CompactionResult(compacted = false)

        override suspend fun generateResponse(
            prompt: String,
            ephemeral: Boolean,
            responseMimeType: String?,
            maxOutputTokens: Int?,
            thinkingEffort: ThinkingEffort?,
        ): LlmResult<String> = LlmResult.Success("")

        override fun generateStream(
            prompt: String,
            ephemeral: Boolean,
            responseMimeType: String?,
            maxOutputTokens: Int?,
            thinkingEffort: ThinkingEffort?,
        ): Flow<LlmResult<LlmStreamChunk>> = flowOf(LlmResult.Success(LlmStreamChunk(done = true)))

        override suspend fun generateTurnResponse(
            inputMessages: List<LlmMessage>,
            tools: List<com.example.looma.data.assistant.tools.ToolSpec>,
            ephemeral: Boolean,
            responseMimeType: String?,
            maxOutputTokens: Int?,
            thinkingEffort: ThinkingEffort?,
        ): LlmResult<com.example.looma.data.assistant.runtime.LlmGenerateResponse> =
            LlmResult.Success(com.example.looma.data.assistant.runtime.LlmGenerateResponse())

        override fun generateTurnStream(
            inputMessages: List<LlmMessage>,
            tools: List<com.example.looma.data.assistant.tools.ToolSpec>,
            ephemeral: Boolean,
            responseMimeType: String?,
            maxOutputTokens: Int?,
            thinkingEffort: ThinkingEffort?,
        ): Flow<LlmResult<LlmStreamChunk>> = flowOf(LlmResult.Success(LlmStreamChunk(done = true)))

        override suspend fun stopResponse() = Unit
    }

    private class FakeAgentRuntimeExecutor(
        override val sessionManager: FakeLlmSessionManager,
    ) : AgentRuntimeExecutor {
        var nextResponseText: String = "Default response"
        var nextMetadata: GenerationMeta? = null

        override suspend fun execute(
            backend: LlmRuntimeBackend,
            request: AgentRequest,
            tools: ToolsProvider?,
            onStep: (AgentStep) -> Unit,
        ): LlmResult<AgentResponse> = LlmResult.Success(AgentResponse(nextResponseText))

        override fun executeStream(
            backend: LlmRuntimeBackend,
            request: AgentRequest,
            tools: ToolsProvider?,
        ): Flow<AgentEvent> = flow {
            emit(AgentEvent.LoopInitiated)
            emit(AgentEvent.StreamToken(nextResponseText))
            val response = if (nextMetadata != null) {
                AgentResponse(nextResponseText, metadata = nextMetadata!!.toLlmMetadata())
            } else {
                AgentResponse(nextResponseText)
            }
            emit(AgentEvent.LoopTerminated(response))
        }

        override suspend fun compactContext(): CompactionResult = CompactionResult(compacted = false)
        override suspend fun interrupt() = Unit
        override suspend fun resetSession() {
            sessionManager.resetSession()
        }

        override suspend fun cleanUp() = Unit
    }

    private class FakeLlmRuntimeBackend(
        override val modelId: String,
    ) : LlmRuntimeBackend {
        override val contextBudgetChars: Int = 8000
        override val maxContextTokens: Int = 4096

        override suspend fun generate(request: LlmGenerateRequest): LlmResult<com.example.looma.data.assistant.runtime.LlmGenerateResponse> =
            LlmResult.Success(com.example.looma.data.assistant.runtime.LlmGenerateResponse())

        override fun generateStream(request: LlmGenerateRequest): Flow<LlmResult<LlmStreamChunk>> =
            flowOf(LlmResult.Success(LlmStreamChunk(done = true)))
    }
}

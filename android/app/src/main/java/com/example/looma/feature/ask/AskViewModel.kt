package com.example.looma.feature.ask

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.looma.data.assistant.AnswerModel
import com.example.looma.data.assistant.AnswerModels
import com.example.looma.data.assistant.GeneratorAvailability
import com.example.looma.data.assistant.HybridStrategy
import com.example.looma.data.assistant.ModelChoice
import com.example.looma.data.assistant.ModelSource
import com.example.looma.data.assistant.ThinkingCapabilities
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.history.AskConversationSummary
import com.example.looma.data.assistant.history.AskHistoryRepository
import com.example.looma.data.assistant.history.StoredChatMessage
import com.example.looma.data.assistant.history.StoredToolCall
import com.example.looma.data.assistant.runtime.AgentEvent
import com.example.looma.data.assistant.runtime.AgentRequest
import com.example.looma.data.assistant.runtime.AgentRuntimeExecutor
import com.example.looma.data.assistant.runtime.InferenceOrigin
import com.example.looma.data.assistant.runtime.InferenceTrace
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmToolCall
import com.example.looma.data.assistant.runtime.RouteReason
import com.example.looma.data.assistant.sessions.CompactionResult
import com.example.looma.data.assistant.tools.AgentSkillSummary
import com.example.looma.data.assistant.tools.SkillCatalog
import com.example.looma.data.assistant.tools.ToolsProvider
import com.example.looma.data.note.NoteRepository
import com.example.looma.data.settings.AppSettings
import com.example.looma.data.settings.SettingsRepository
import com.example.looma.domain.model.Note
import com.example.looma.domain.model.NoteId
import com.example.looma.domain.model.NotePath
import com.example.looma.domain.model.Vault
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class AskIssue { Run, Timeout, NoModel, ModelUnavailable, Save }

internal enum class ChatRole { User, Assistant }

internal data class ChatToolCall(
    val id: String = UUID.randomUUID().toString(),
    val toolName: String,
    val argumentsJson: String = "{}",
    val output: String? = null,
    val isError: Boolean = false,
    val isRunning: Boolean = false,
)

internal data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatRole,
    val text: String,
    val thinking: String = "",
    val toolCalls: List<ChatToolCall> = emptyList(),
    val isStreaming: Boolean = false,
    val meta: InferenceTrace? = null,
    val error: LlmError? = null,
    val savedNoteId: NoteId? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

internal sealed interface AskStatus {
    data object Thinking : AskStatus
    data class ToolCalling(val toolName: String) : AskStatus
    data object Compacting : AskStatus
}

internal sealed interface AskPhase {
    data object Idle : AskPhase
    data class Running(val status: AskStatus = AskStatus.Thinking) : AskPhase
    data object Saving : AskPhase
}

internal data class AskState(
    val vaultName: String,
    val models: List<AnswerModel>,
    val choice: ModelChoice?,
    val messages: List<ChatMessage> = emptyList(),
    val phase: AskPhase = AskPhase.Idle,
    val compactionNotice: CompactionResult? = null,
    val issue: AskIssue? = null,
    val conversationId: String? = null,
    val conversations: List<AskConversationSummary> = emptyList(),
    val skills: List<AgentSkillSummary> = emptyList(),
) {
    val busy: Boolean get() = phase != AskPhase.Idle
    val saving: Boolean get() = phase is AskPhase.Saving
    val modelUnavailable: Boolean
        get() = choice != null && (
            choice.model.availability is GeneratorAvailability.Unavailable ||
                (choice.strategy != null && choice.strategy !in choice.model.strategies)
            )
    val displayIssue: AskIssue? get() = issue ?: AskIssue.ModelUnavailable.takeIf { modelUnavailable }
}

internal fun interface HybridAsk {
    fun stream(
        strategy: HybridStrategy,
        request: AgentRequest,
        tools: ToolsProvider,
        conversationUsesCloud: Boolean,
    ): Flow<AgentEvent>
}

internal interface AskModelSettings {
    val settings: Flow<AppSettings>
    suspend fun setAskModel(choice: ModelChoice)
}

internal fun interface AskNoteSaver {
    suspend fun saveNote(vault: Vault, title: String, content: String): Note
}

internal class AskViewModel(
    private val vault: Vault,
    private val executor: AgentRuntimeExecutor,
    private val tools: ToolsProvider,
    private val models: AnswerModels,
    private val noteSaver: AskNoteSaver,
    private val modelSettings: AskModelSettings,
    private val history: AskHistoryRepository = NoopAskHistoryRepository,
    private val skills: SkillCatalog? = null,
    private val hybrid: HybridAsk? = null,
) : ViewModel() {
    constructor(
        vault: Vault,
        executor: AgentRuntimeExecutor,
        tools: ToolsProvider,
        models: AnswerModels,
        notes: NoteRepository,
        settings: SettingsRepository,
        history: AskHistoryRepository = NoopAskHistoryRepository,
        skills: SkillCatalog? = null,
        hybrid: HybridAsk? = null,
    ) : this(
        vault = vault,
        executor = executor,
        tools = tools,
        models = models,
        noteSaver = AskNoteSaver { v, title, content -> notes.createWithContent(v, title, content) },
        modelSettings = object : AskModelSettings {
            override val settings: Flow<AppSettings> = settings.settings
            override suspend fun setAskModel(choice: ModelChoice) = settings.setAskModel(choice)
        },
        history = history,
        skills = skills,
        hybrid = hybrid,
    )
    private val mutable = MutableStateFlow(
        models.installed().let { installed ->
            AskState(vault.name, installed, restoredChoice(installed, null, null, null))
        },
    )
    val state = mutable.asStateFlow()
    private var task: Job? = null
    private var loadJob: Job? = null
    private var conversationEpoch: Long = 0L
    private var picked = false

    init {
        skills?.let { catalog ->
            viewModelScope.launch {
                catalog.skills.collect { list ->
                    mutable.update { it.copy(skills = list) }
                }
            }
            refreshSkills()
        }
        viewModelScope.launch {
            history.conversations(vault.id.value).collect { list ->
                mutable.update { it.copy(conversations = list) }
            }
        }
        viewModelScope.launch {
            var lastStored: AppSettings? = null
            combine(models.models, modelSettings.settings) { installed, stored -> installed to stored }
                .collect { (installed, stored) ->
                    val settingsChanged = lastStored != null && (
                        lastStored?.askModelId != stored.askModelId ||
                            lastStored?.askEffort != stored.askEffort ||
                            lastStored?.askStrategy != stored.askStrategy
                        )
                    lastStored = stored
                    mutable.update { current ->
                        val next = if (!picked || settingsChanged) {
                            picked = false
                            restoredChoice(installed, stored.askModelId, stored.askEffort, stored.askStrategy)
                        } else {
                            keptChoice(installed, current.choice)
                        }
                        current.copy(models = installed, choice = next)
                    }
                }
        }
    }

    fun refreshSkills() {
        val catalog = skills ?: return
        viewModelScope.launch { catalog.refresh() }
    }

    fun setSkillEnabled(name: String, enabled: Boolean) {
        val catalog = skills ?: return
        viewModelScope.launch { catalog.setEnabled(name, enabled) }
    }

    fun refreshModels() {
        models.refresh()
        val installed = models.installed()
        mutable.update { current ->
            if (current.models == installed) current else current.copy(models = installed, choice = keptChoice(installed, current.choice))
        }
        if (mutable.value.choice?.model?.availability is GeneratorAvailability.Downloadable) {
            prepareSelectedModel()
        }
    }

    fun select(model: AnswerModel) = pick { current ->
        if (model !in current.models) return@pick current
        val prev = current.choice
        current.copy(choice = normalizeChoice(model, prev?.effort, prev?.strategy))
    }

    fun setEffort(effort: ThinkingEffort) = pick { current ->
        val choice = current.choice ?: return@pick current
        if (effort !in choice.model.efforts) current else current.copy(choice = choice.copy(effort = effort))
    }

    fun setStrategy(strategy: HybridStrategy) = pick { current ->
        val choice = current.choice ?: return@pick current
        if (strategy !in choice.model.strategies) current else current.copy(choice = choice.copy(strategy = strategy))
    }

    fun prepareSelectedModel() {
        val model = mutable.value.choice?.model ?: return
        viewModelScope.launch {
            models.prepare(model).onFailure {
                mutable.update { it.copy(issue = AskIssue.Run) }
            }
        }
    }

    private fun pick(change: (AskState) -> AskState) {
        val before = mutable.value.choice
        mutable.update(change)
        val choice = mutable.value.choice ?: return
        if (choice == before) return
        picked = true
        viewModelScope.launch { modelSettings.setAskModel(choice) }
    }

    fun ask(question: String) {
        val trimmed = question.trim()
        if (trimmed.isEmpty() || mutable.value.busy) return
        sendTurn(trimmed, appendUserMessage = true)
    }

    fun retry() {
        val current = mutable.value
        if (current.busy || task?.isActive == true) return
        val messages = current.messages
        val lastUser = messages.lastOrNull { it.role == ChatRole.User } ?: return
        val trimmedList = if (messages.lastOrNull()?.role == ChatRole.Assistant) {
            messages.dropLast(1)
        } else {
            messages
        }
        val priorHistory = trimmedList.dropLast(1).toLlmMessages()
        mutable.update { it.copy(messages = trimmedList, issue = null) }
        sendTurn(lastUser.text, appendUserMessage = false, priorHistory = priorHistory)
    }

    private fun sendTurn(
        question: String,
        appendUserMessage: Boolean,
        priorHistory: List<LlmMessage>? = null,
    ) {
        val choice = mutable.value.choice
        val backend = choice?.takeIf { !mutable.value.modelUnavailable }?.let { models.backend(it.model) }
        if (backend == null) {
            mutable.update { it.copy(issue = if (choice == null) AskIssue.NoModel else AskIssue.ModelUnavailable) }
            return
        }
        val conversationUsesCloud = mutable.value.messages.any { msg ->
            msg.meta?.origin == InferenceOrigin.Cloud && msg.toolCalls.any { it.toolName != RETRIEVE_CONTEXT_TOOL }
        }

        val assistantId = UUID.randomUUID().toString()
        conversationEpoch++
        loadJob?.cancel()
        loadJob = null
        mutable.update { current ->
            val updated = buildList {
                addAll(current.messages)
                if (appendUserMessage) {
                    add(ChatMessage(role = ChatRole.User, text = question))
                }
                add(ChatMessage(id = assistantId, role = ChatRole.Assistant, text = "", isStreaming = true))
            }
            current.copy(
                messages = updated,
                issue = null,
                conversationId = current.conversationId ?: UUID.randomUUID().toString(),
            )
        }

        val maxSteps = 2 + choice.effort.investigationSteps * 2

        start(AskPhase.Running(AskStatus.Thinking), AskIssue.Run, assistantId) {
            if (priorHistory != null) {
                executor.sessionManager.replaceHistory(priorHistory)
            }
            val enabledSkills = skills?.enabledSkills() ?: mutable.value.skills.filter { it.enabled }
            val request = AgentRequest(
                question = question,
                systemInstruction = buildSystemInstruction(vault.name, enabledSkills),
                maxSteps = maxSteps,
                thinkingEffort = choice.effort,
            )
            var separateNextThinking = false
            val strategy = choice.strategy
            val events = if (choice.model.source == ModelSource.Hybrid && strategy != null && hybrid != null) {
                hybrid.stream(strategy, request, tools, conversationUsesCloud)
            } else {
                executor.executeStream(backend, request, tools)
            }
            events.collect { event ->
                when (event) {
                    AgentEvent.LoopInitiated -> {
                        mutable.update { it.copy(phase = AskPhase.Running(AskStatus.Thinking)) }
                    }
                    is AgentEvent.StepStarted -> {
                        mutable.update { it.copy(phase = AskPhase.Running(AskStatus.Thinking)) }
                    }
                    is AgentEvent.StreamToken -> {
                        val needsSep = separateNextThinking && event.thinking.isNotEmpty()
                        if (event.thinking.isNotEmpty()) separateNextThinking = false
                        updateAssistant(assistantId) { msg ->
                            val nextThinking = if (event.thinking.isEmpty()) {
                                msg.thinking
                            } else if (needsSep && msg.thinking.isNotEmpty()) {
                                msg.thinking + "\n\n" + event.thinking
                            } else {
                                msg.thinking + event.thinking
                            }
                            msg.copy(
                                text = msg.text + event.token,
                                thinking = nextThinking,
                                isStreaming = true,
                            )
                        }
                    }
                    is AgentEvent.ToolCallStarted -> {
                        separateNextThinking = true
                        updateAssistant(assistantId) { msg ->
                            msg.copy(
                                toolCalls = msg.toolCalls + ChatToolCall(
                                    id = event.callId.ifBlank { UUID.randomUUID().toString() },
                                    toolName = event.toolName,
                                    argumentsJson = event.argumentsJson,
                                    isRunning = true,
                                ),
                            )
                        }
                        mutable.update {
                            it.copy(phase = AskPhase.Running(AskStatus.ToolCalling(event.toolName)))
                        }
                    }
                    is AgentEvent.ToolCallFinished -> {
                        updateAssistant(assistantId) { msg ->
                            val byId = if (event.callId.isNotBlank()) {
                                msg.toolCalls.indexOfLast { it.id == event.callId }
                            } else {
                                -1
                            }
                            val idx = if (byId >= 0) {
                                byId
                            } else {
                                msg.toolCalls.indexOfLast { it.isRunning && it.toolName == event.toolName }
                            }
                            if (idx < 0) {
                                msg
                            } else {
                                val updatedCalls = msg.toolCalls.toMutableList()
                                updatedCalls[idx] = updatedCalls[idx].copy(
                                    output = event.output,
                                    isError = event.isError,
                                    isRunning = false,
                                )
                                msg.copy(toolCalls = updatedCalls)
                            }
                        }
                        mutable.update { it.copy(phase = AskPhase.Running(AskStatus.Thinking)) }
                    }
                    is AgentEvent.ContextCompacted -> {
                        if (event.result.compacted) {
                            mutable.update {
                                it.copy(
                                    phase = AskPhase.Running(AskStatus.Compacting),
                                    compactionNotice = event.result,
                                )
                            }
                        }
                    }
                    is AgentEvent.LoopTerminated -> {
                        updateAssistant(assistantId) { msg ->
                            msg.copy(
                                text = event.response.text.ifBlank { msg.text },
                                thinking = msg.thinking.ifBlank { event.response.thinking },
                                toolCalls = msg.toolCalls.map { if (it.isRunning) it.copy(isRunning = false) else it },
                                isStreaming = false,
                                meta = event.response.trace,
                            )
                        }
                        persistCurrentConversation()
                    }
                    AgentEvent.LoopCancelled -> {
                        finalizeCancelledAssistant(assistantId)
                        executor.sessionManager.replaceHistory(mutable.value.messages.toLlmMessages())
                        persistCurrentConversation()
                    }
                    is AgentEvent.Error -> {
                        updateAssistant(assistantId) { msg ->
                            msg.copy(
                                toolCalls = msg.toolCalls.map { if (it.isRunning) it.copy(isRunning = false) else it },
                                isStreaming = false,
                                error = event.error,
                            )
                        }
                        persistCurrentConversation()
                    }
                }
            }
        }
    }

    fun newChat() {
        if (mutable.value.saving) return
        conversationEpoch++
        loadJob?.cancel()
        loadJob = null
        val runningTask = task
        task = null
        runningTask?.cancel()
        viewModelScope.launch {
            executor.interrupt()
            executor.resetSession()
            mutable.update {
                it.copy(
                    messages = emptyList(),
                    phase = AskPhase.Idle,
                    compactionNotice = null,
                    issue = null,
                    conversationId = null,
                )
            }
        }
    }

    fun loadConversation(conversationId: String) {
        if (mutable.value.busy) return
        val token = ++conversationEpoch
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val stored = history.loadMessages(conversationId)
            currentCoroutineContext().ensureActive()
            if (conversationEpoch != token || mutable.value.busy) return@launch
            val loaded = stored.map { it.toChatMessage(vault) }
            executor.sessionManager.replaceHistory(loaded.toLlmMessages())
            currentCoroutineContext().ensureActive()
            if (conversationEpoch != token || mutable.value.busy) return@launch
            var hasRestoredChoice = false
            mutable.update { current ->
                if (conversationEpoch != token || current.busy) return@update current
                val savedSummary = current.conversations.firstOrNull { it.id == conversationId }
                val savedModelId = savedSummary?.modelId
                val savedEffort = savedSummary?.thinkingEffort?.let { name ->
                    ThinkingEffort.entries.firstOrNull { it.name == name }
                }
                val restored = if (savedModelId != null) {
                    current.models.firstOrNull { it.id == savedModelId }?.let { model ->
                        normalizeChoice(model, savedEffort ?: current.choice?.effort, current.choice?.strategy)
                    }
                } else if (savedEffort != null) {
                    current.choice?.let { choice ->
                        normalizeChoice(choice.model, savedEffort, choice.strategy)
                    }
                } else {
                    null
                }
                if (restored != null) hasRestoredChoice = true
                current.copy(
                    conversationId = conversationId,
                    messages = loaded,
                    choice = restored ?: current.choice,
                    compactionNotice = null,
                    issue = null,
                )
            }
            if (hasRestoredChoice) picked = true
        }
    }

    fun deleteConversation(conversationId: String) {
        if (mutable.value.saving) return
        val isCurrent = conversationId == mutable.value.conversationId
        if (isCurrent) {
            conversationEpoch++
            loadJob?.cancel()
            loadJob = null
            val runningTask = task
            task = null
            runningTask?.cancel()
        }
        viewModelScope.launch {
            history.deleteConversation(conversationId)
            if (isCurrent) {
                executor.interrupt()
                executor.resetSession()
                mutable.update {
                    it.copy(
                        messages = emptyList(),
                        conversationId = null,
                        compactionNotice = null,
                        issue = null,
                        phase = AskPhase.Idle,
                    )
                }
            }
        }
    }

    fun saveMessage(messageId: String, title: String) {
        val current = mutable.value
        if (current.busy || title.isBlank()) return
        val message = current.messages.firstOrNull { it.id == messageId && it.role == ChatRole.Assistant } ?: return
        if (message.savedNoteId != null || message.text.isBlank()) return
        start(AskPhase.Saving, AskIssue.Save) {
            val note = noteSaver.saveNote(vault, title, message.text)
            updateAssistant(messageId) { it.copy(savedNoteId = note.id) }
            persistCurrentConversation()
        }
    }

    fun cancel() {
        if (mutable.value.saving) return
        val runningTask = task
        task = null
        runningTask?.cancel()
        viewModelScope.launch {
            executor.interrupt()
            var cleanedMessages: List<ChatMessage> = emptyList()
            mutable.update { current ->
                val cleaned = current.messages.mapNotNull { msg ->
                    if (!msg.isStreaming) {
                        msg
                    } else if (msg.text.isBlank() && msg.thinking.isBlank() && msg.toolCalls.isEmpty()) {
                        null
                    } else {
                        msg.copy(
                            isStreaming = false,
                            toolCalls = msg.toolCalls.map { if (it.isRunning) it.copy(isRunning = false) else it },
                        )
                    }
                }
                cleanedMessages = cleaned
                current.copy(messages = cleaned, phase = AskPhase.Idle)
            }
            executor.sessionManager.replaceHistory(cleanedMessages.toLlmMessages())
            persistCurrentConversation()
        }
    }

    private suspend fun persistCurrentConversation() {
        val current = mutable.value
        val conversationId = current.conversationId ?: return
        val persistedMessages = current.messages.filter { !it.isStreaming }
        if (persistedMessages.isEmpty()) return
        val now = System.currentTimeMillis()
        val createdAt = current.conversations.firstOrNull { it.id == conversationId }?.createdAt ?: now
        val title = persistedMessages
            .firstOrNull { it.role == ChatRole.User }
            ?.text
            ?.lineSequence()
            ?.firstOrNull()
            ?.trim()
            ?.take(80)
            .orEmpty()
            .ifBlank { vault.name }
        val summary = AskConversationSummary(
            id = conversationId,
            vaultId = vault.id.value,
            title = title,
            createdAt = createdAt,
            updatedAt = now,
            modelId = current.choice?.model?.id,
            thinkingEffort = current.choice?.effort?.name,
        )
        history.saveConversation(
            summary = summary,
            messages = persistedMessages.map { msg -> msg.toStored(msg.createdAt) },
        )
    }

    private fun updateAssistant(assistantId: String, transform: (ChatMessage) -> ChatMessage) {
        mutable.update { current ->
            current.copy(
                messages = current.messages.map { msg ->
                    if (msg.id == assistantId) transform(msg) else msg
                },
            )
        }
    }

    private fun finalizeCancelledAssistant(assistantId: String) {
        mutable.update { current ->
            val updated = current.messages.mapNotNull { msg ->
                if (msg.id != assistantId) {
                    msg
                } else if (msg.text.isBlank() && msg.thinking.isBlank() && msg.toolCalls.isEmpty()) {
                    null
                } else {
                    msg.copy(
                        isStreaming = false,
                        toolCalls = msg.toolCalls.map { if (it.isRunning) it.copy(isRunning = false) else it },
                    )
                }
            }
            current.copy(messages = updated)
        }
    }

    private fun start(
        phase: AskPhase,
        failure: AskIssue,
        streamingAssistantId: String? = null,
        action: suspend () -> Unit,
    ) {
        if (mutable.value.busy || task?.isActive == true) return
        mutable.update { it.copy(phase = phase, issue = null) }
        val currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                action()
            } catch (_: TimeoutCancellationException) {
                streamingAssistantId?.let(::finalizeCancelledAssistant)
                executor.sessionManager.replaceHistory(mutable.value.messages.toLlmMessages())
                persistCurrentConversation()
                mutable.update { it.copy(issue = AskIssue.Timeout) }
            } catch (cancel: CancellationException) {
                streamingAssistantId?.let(::finalizeCancelledAssistant)
                throw cancel
            } catch (error: Throwable) {
                if (error !is Exception && error !is LinkageError) throw error
                streamingAssistantId?.let { id ->
                    updateAssistant(id) {
                        it.copy(
                            isStreaming = false,
                            toolCalls = it.toolCalls.map { c -> if (c.isRunning) c.copy(isRunning = false) else c },
                            error = it.error ?: LlmError.Failed(error.message),
                        )
                    }
                }
                persistCurrentConversation()
                if (streamingAssistantId == null) {
                    mutable.update { it.copy(issue = failure) }
                }
            } finally {
                if (task === coroutineContext[Job]) {
                    task = null
                    mutable.update { it.copy(phase = AskPhase.Idle) }
                }
            }
        }
        task = currentJob
        currentJob.start()
    }
}

private fun buildSystemInstruction(
    vaultName: String,
    enabledSkills: List<AgentSkillSummary> = emptyList(),
): String = buildString {
    append(
        "You are Looma, a helpful assistant for the user's personal Markdown note vault \"$vaultName\". " +
            "Respond naturally in the user's language using clear Markdown. " +
            "When the user's question may depend on their notes, use the available vault tools " +
            "(search_vault for semantic search, keyword_search for exact text, list_notes to browse by folder/tag, " +
            "read_note to inspect a note, get_note_links for wiki links/backlinks, and create_note to create a new note) " +
            "and cite note paths when referencing them.",
    )
    if (enabledSkills.isNotEmpty()) {
        appendLine()
        appendLine()
        appendLine("Available skills (call `load_skill` with `skill_name` when a task matches):")
        for (skill in enabledSkills) {
            appendLine("- ${skill.name}: ${skill.description}")
        }
    }
}.trimEnd()

private const val RETRIEVE_CONTEXT_TOOL = "retrieve_context"

private fun normalizeChoice(
    model: AnswerModel,
    preferredEffort: ThinkingEffort?,
    preferredStrategy: HybridStrategy?,
    keepUnsupportedStrategy: Boolean = false,
): ModelChoice = ModelChoice(
    model = model,
    effort = ThinkingCapabilities.clampEffort(model, preferredEffort),
    strategy = preferredStrategy?.takeIf { model.strategies.isNotEmpty() && (keepUnsupportedStrategy || it in model.strategies) }
        ?: model.defaultStrategy,
)

private fun keptChoice(installed: List<AnswerModel>, previous: ModelChoice?): ModelChoice? =
    previous?.let { prev ->
        installed.firstOrNull { it.id == prev.model.id }?.let { normalizeChoice(it, prev.effort, prev.strategy, keepUnsupportedStrategy = true) }
    } ?: installed.firstOrNull()?.let { normalizeChoice(it, null, null) }

private fun restoredChoice(
    installed: List<AnswerModel>,
    modelId: String?,
    effortName: String?,
    strategyName: String?,
): ModelChoice? {
    val model = installed.firstOrNull { it.id == modelId }
        ?: return installed.firstOrNull()?.let { normalizeChoice(it, null, null) }
    return normalizeChoice(
        model = model,
        preferredEffort = ThinkingEffort.entries.firstOrNull { it.name == effortName },
        preferredStrategy = HybridStrategy.entries.firstOrNull { it.name == strategyName },
        keepUnsupportedStrategy = true,
    )
}

private object NoopAskHistoryRepository : AskHistoryRepository {
    override fun conversations(vaultId: String): Flow<List<AskConversationSummary>> = flowOf(emptyList())
    override suspend fun loadMessages(conversationId: String): List<StoredChatMessage> = emptyList()
    override suspend fun saveConversation(summary: AskConversationSummary, messages: List<StoredChatMessage>) = Unit
    override suspend fun deleteConversation(conversationId: String) = Unit
}

private fun List<ChatMessage>.toLlmMessages(): List<LlmMessage> = buildList {
    for (msg in this@toLlmMessages) {
        if (msg.error != null) continue
        when (msg.role) {
            ChatRole.User -> {
                if (msg.text.isNotBlank()) {
                    add(LlmMessage(role = LlmRole.User, content = msg.text))
                }
            }
            ChatRole.Assistant -> {
                val completedCalls = msg.toolCalls.filter { it.output != null && it.toolName != RETRIEVE_CONTEXT_TOOL }
                if (completedCalls.isNotEmpty()) {
                    add(
                        LlmMessage(
                            role = LlmRole.Model,
                            content = "",
                            toolCalls = completedCalls.map { call ->
                                LlmToolCall(
                                    id = call.id,
                                    name = call.toolName,
                                    argumentsJson = call.argumentsJson,
                                )
                            },
                        ),
                    )
                    for (call in completedCalls) {
                        val outputText = call.output.orEmpty()
                        val toolContent = if (call.isError) {
                            "Tool '${call.toolName}' error:\n$outputText"
                        } else {
                            "Tool '${call.toolName}' result:\n$outputText"
                        }
                        add(
                            LlmMessage(
                                role = LlmRole.Tool,
                                content = toolContent,
                                toolCallId = call.id,
                                toolName = call.toolName,
                                isToolError = call.isError,
                            ),
                        )
                    }
                }
                if (msg.text.isNotBlank()) {
                    add(LlmMessage(role = LlmRole.Model, content = msg.text))
                }
            }
        }
    }
}

private fun ChatMessage.toStored(createdAt: Long): StoredChatMessage = StoredChatMessage(
    id = id,
    role = role.name,
    text = text,
    thinking = thinking,
    origin = meta?.origin?.name,
    errorCode = error?.toStoredCode(),
    savedNotePath = savedNoteId?.path?.relativePath,
    createdAt = createdAt,
    routeReason = meta?.reason?.name,
    toolCalls = toolCalls.map {
        StoredToolCall(
            id = it.id,
            toolName = it.toolName,
            argumentsJson = it.argumentsJson,
            output = it.output,
            isError = it.isError,
        )
    },
)

private fun StoredChatMessage.toChatMessage(vault: Vault): ChatMessage = ChatMessage(
    id = id,
    role = ChatRole.entries.firstOrNull { it.name == role } ?: ChatRole.Assistant,
    text = text,
    thinking = thinking,
    toolCalls = toolCalls.map {
        ChatToolCall(
            id = it.id,
            toolName = it.toolName,
            argumentsJson = it.argumentsJson,
            output = it.output,
            isError = it.isError,
            isRunning = false,
        )
    },
    isStreaming = false,
    meta = origin?.let { name -> InferenceOrigin.entries.firstOrNull { it.name == name } }?.let {
        InferenceTrace(it, RouteReason.entries.firstOrNull { reason -> reason.name == routeReason })
    },
    error = errorCode?.toStoredError(),
    savedNoteId = savedNotePath?.let { NoteId(vault.id, NotePath(it)) },
    createdAt = createdAt,
)

private fun LlmError.toStoredCode(): String = when (this) {
    LlmError.Offline -> "offline"
    LlmError.OnDeviceUnavailable -> "unavailable"
    LlmError.OnDeviceBusy -> "busy"
    LlmError.OnDeviceDeclined -> "declined"
    LlmError.ContextTooLong -> "context_too_long"
    LlmError.AppCheckFailed -> "app_check"
    LlmError.QuotaExceeded -> "quota_exceeded"
    is LlmError.AuthFailed -> if (message == null) "auth_failed" else "auth_failed:$message"
    is LlmError.Failed -> if (message == null) "failed" else "failed:$message"
}

private fun String.toStoredError(): LlmError = when {
    this == "offline" -> LlmError.Offline
    this == "unavailable" -> LlmError.OnDeviceUnavailable
    this == "busy" -> LlmError.OnDeviceBusy
    this == "declined" -> LlmError.OnDeviceDeclined
    this == "context_too_long" -> LlmError.ContextTooLong
    this == "app_check" -> LlmError.AppCheckFailed
    this == "quota_exceeded" -> LlmError.QuotaExceeded
    this == "auth_failed" -> LlmError.AuthFailed()
    startsWith("auth_failed:") -> LlmError.AuthFailed(removePrefix("auth_failed:"))
    this == "failed" -> LlmError.Failed()
    startsWith("failed:") -> LlmError.Failed(removePrefix("failed:"))
    else -> LlmError.Failed(this)
}

package com.example.looma.feature.agent.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.localmodel.LocalHttpAiSettings
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentRunUpdate
import com.example.looma.feature.agent.data.AgentRuntime
import com.example.looma.feature.agent.data.local.InstalledLocalModel
import com.example.looma.feature.agent.data.local.LocalInferenceRuntime
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.data.toAgentFailure
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.AgentMessage
import com.example.looma.feature.agent.domain.AgentMessageRole
import com.example.looma.feature.agent.domain.AgentModelChoice
import com.example.looma.feature.agent.domain.AgentModelOption
import com.example.looma.feature.agent.domain.AgentModelSelection
import com.example.looma.feature.agent.domain.AgentToolCall
import com.example.looma.feature.agent.domain.AgentToolStatus
import com.example.looma.feature.agent.domain.AgentUiState
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ON_DEVICE_CONNECTION_ID
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ThinkingCapabilities
import com.example.looma.feature.agent.domain.ThinkingEffort
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AgentViewModel(
    private val repository: AgentProviderRepository,
    private val localModels: LocalModelRepository?,
    private val localEngine: LocalInferenceRuntime,
    private val runtime: AgentRuntime,
    private val vaults: VaultRepository,
    private val notes: NoteStore,
    private val localHttpAiSettings: Flow<LocalHttpAiSettings>? = null,
    private val flushIntervalMs: Long = STREAM_FLUSH_INTERVAL_MS,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AgentUiState())
    val uiState: StateFlow<AgentUiState> = _uiState.asStateFlow()

    private var runJob: Job? = null
    private var nextMessageId = 1L
    private var activeVault: Vault? = null
    private var hadLocalHttpOption = false

    init {
        viewModelScope.launch {
            combine(
                repository.connections,
                localModels?.installed ?: flowOf(emptyList()),
                localHttpAiSettings ?: flowOf(null),
                repository.selection,
                repository.loaded,
            ) { connections, installedLocal, localHttp, choice, loaded ->
                ModelInputs(connections, installedLocal, localHttp, choice, loaded)
            }.collect { inputs ->
                applyModels(inputs)
            }
        }
        viewModelScope.launch {
            var initialized = false
            vaults.currentVault.collect { vault ->
                val changed = initialized && activeVault?.id != vault?.id
                activeVault = vault
                initialized = true
                _uiState.update { current ->
                    current.copy(vaultName = vault?.let { File(it.rootPath).name }.orEmpty())
                }
                if (changed) {
                    invalidateConversation()
                }
                refreshSessions(vault?.id)
                refreshSkills(vault)
            }
        }
        viewModelScope.launch {
            repository.disabledSkills.collect {
                refreshSkills(activeVault)
            }
        }
    }

    fun openModelSheet() {
        if (_uiState.value.running) return
        _uiState.update { it.copy(showModelSheet = true, showHistorySheet = false, showSkillsSheet = false) }
    }

    fun dismissModelSheet() {
        _uiState.update { it.copy(showModelSheet = false) }
    }

    fun openHistorySheet() {
        if (_uiState.value.running) return
        _uiState.update { it.copy(showHistorySheet = true, showModelSheet = false, showSkillsSheet = false) }
        viewModelScope.launch { refreshSessions(activeVault?.id) }
    }

    fun dismissHistorySheet() {
        _uiState.update { it.copy(showHistorySheet = false) }
    }

    fun openSkillsSheet() {
        if (_uiState.value.running) return
        _uiState.update { it.copy(showSkillsSheet = true, showModelSheet = false, showHistorySheet = false) }
        viewModelScope.launch { refreshSkills(activeVault) }
    }

    fun dismissSkillsSheet() {
        _uiState.update { it.copy(showSkillsSheet = false) }
    }

    fun toggleSkill(name: String, enabled: Boolean) {
        if (_uiState.value.running) return
        repository.setSkillEnabled(name, enabled)
    }

    fun selectSession(sessionId: String) {
        val vaultId = activeVault?.id ?: return
        if (_uiState.value.running) return
        _uiState.update { it.copy(showHistorySheet = false) }
        if (_uiState.value.currentSessionId == sessionId) return
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { runtime.loadSession(vaultId, sessionId) }
            nextMessageId = (loaded.maxOfOrNull { it.id } ?: 0L) + 1L
            _uiState.update {
                it.copy(
                    currentSessionId = sessionId,
                    messages = loaded,
                    answerSaveFailure = null,
                )
            }
        }
    }

    fun deleteSession(sessionId: String) {
        val vaultId = activeVault?.id ?: return
        if (_uiState.value.running) return
        viewModelScope.launch {
            val deletingActive = _uiState.value.currentSessionId == sessionId
            withContext(Dispatchers.IO) { runtime.deleteSession(vaultId, sessionId) }
            if (deletingActive) {
                nextMessageId = 1L
                _uiState.update { it.copy(currentSessionId = null, messages = emptyList()) }
            }
            refreshSessions(vaultId)
        }
    }

    fun selectModel(option: AgentModelOption) {
        if (_uiState.value.running) return
        val current = _uiState.value.selection
        val effort = if (
            current != null &&
            current.connectionId == option.connectionId &&
            current.modelId == option.modelId
        ) {
            current.effort
        } else {
            ThinkingEffort.OFF
        }
        repository.selectModel(
            AgentModelChoice(
                connectionId = option.connectionId,
                modelId = option.modelId,
                effort = effort,
            ),
        )
    }

    fun setEffort(effort: ThinkingEffort) {
        if (_uiState.value.running) return
        repository.setEffort(effort)
    }

    fun send(prompt: String) {
        startRun(prompt.trim(), appendUserMessage = true)
    }

    fun retryLast() {
        val state = _uiState.value
        if (state.running || state.savingAnswer || !state.loaded || state.selection == null) return
        val last = state.messages.lastOrNull() ?: return
        if (last.role != AgentMessageRole.ASSISTANT) return
        val prompt = state.messages.dropLast(1).lastOrNull { it.role == AgentMessageRole.USER }?.text ?: return
        _uiState.update { it.copy(messages = it.messages.dropLast(1)) }
        startRun(prompt, appendUserMessage = false)
    }

    private fun startRun(prompt: String, appendUserMessage: Boolean) {
        val text = prompt.trim()
        val state = _uiState.value
        val selection = state.selection
        if (
            text.isEmpty() ||
            state.running ||
            state.savingAnswer ||
            !state.loaded ||
            selection == null
        ) {
            return
        }

        val userMessage = if (appendUserMessage) AgentMessage(nextMessageId++, AgentMessageRole.USER, text) else null
        val assistantId = nextMessageId++
        val assistantMessage = AgentMessage(assistantId, AgentMessageRole.ASSISTANT, "")
        val newMessages = buildList {
            if (userMessage != null) add(userMessage)
            add(assistantMessage)
        }
        _uiState.update {
            it.copy(messages = it.messages + newMessages, running = true, answerSaveFailure = null)
        }

        runJob = viewModelScope.launch {
            val buffer = StreamingReplyBuffer()
            val flushJob = launch {
                while (isActive) {
                    delay(flushIntervalMs)
                    flushBuffered(assistantId, buffer)
                }
            }
            try {
                val connection = if (selection.isLocal) {
                    null
                } else {
                    repository.connectionById(selection.connectionId)
                        ?: throw ModelRequestException(AgentFailure.INVALID_CONFIGURATION)
                }
                val sessionId = runtime.run(
                    prompt = text,
                    connection = connection,
                    modelId = selection.modelId,
                    effort = selection.effort,
                    onUpdate = { update ->
                        when (update) {
                            is AgentRunUpdate.Text -> buffer.appendText(update.text)
                            is AgentRunUpdate.Thinking -> buffer.appendThinking(update.text)
                            is AgentRunUpdate.ToolStarted -> startTool(assistantId, update, buffer)
                            is AgentRunUpdate.ToolFinished -> finishTool(assistantId, update, buffer)
                        }
                    },
                )
                flushJob.cancel()
                val (finalText, finalThinking) = buffer.snapshot()
                _uiState.update { current ->
                    current.copy(
                        currentSessionId = sessionId,
                        messages = current.messages.map { message ->
                            if (message.id != assistantId) {
                                message
                            } else {
                                val finalized = message.copy(
                                    text = finalText,
                                    thinking = finalThinking,
                                    tools = message.tools.map { call ->
                                        if (call.isRunning) call.copy(status = AgentToolStatus.FAILED) else call
                                    },
                                )
                                if (finalized.text.isBlank() && finalized.failure == null && !finalized.cancelled) {
                                    finalized.copy(failure = AgentFailure.EMPTY_RESPONSE)
                                } else {
                                    finalized
                                }
                            }
                        },
                    )
                }
                refreshSessions(activeVault?.id)
            } catch (cancel: CancellationException) {
                flushJob.cancel()
                val (finalText, finalThinking) = buffer.snapshot()
                _uiState.update { current ->
                    current.copy(
                        messages = current.messages.map { message ->
                            if (message.id == assistantId) {
                                message.copy(
                                    text = finalText,
                                    thinking = finalThinking,
                                    cancelled = true,
                                    tools = message.tools.map { call ->
                                        if (call.isRunning) call.copy(status = AgentToolStatus.FAILED) else call
                                    },
                                )
                            } else {
                                message
                            }
                        },
                    )
                }
                throw cancel
            } catch (error: Throwable) {
                flushJob.cancel()
                val (finalText, finalThinking) = buffer.snapshot()
                val failure = error.toAgentFailure()
                _uiState.update { current ->
                    current.copy(
                        messages = current.messages.map { message ->
                            if (message.id == assistantId) {
                                message.copy(
                                    text = finalText,
                                    thinking = finalThinking,
                                    failure = failure,
                                    tools = message.tools.map { call ->
                                        if (call.isRunning) call.copy(status = AgentToolStatus.FAILED) else call
                                    },
                                )
                            } else {
                                message
                            }
                        },
                    )
                }
            } finally {
                flushJob.cancel()
                runJob = null
                _uiState.update { it.copy(running = false) }
            }
        }
    }

    fun cancelResponse() {
        runtime.cancelActiveLocal()
        runJob?.cancel()
    }

    fun saveAnswer(messageId: Long, title: String) {
        val state = _uiState.value
        if (state.running || state.savingAnswer) return
        val cleanTitle = title.trim()
        val message = state.messages.firstOrNull {
            it.id == messageId && it.role == AgentMessageRole.ASSISTANT && it.text.isNotBlank()
        } ?: return
        if (cleanTitle.isEmpty()) return
        _uiState.update { it.copy(savingAnswer = true, answerSaveFailure = null) }
        viewModelScope.launch {
            try {
                val note = notes.create(title = cleanTitle, content = message.text)
                _uiState.update { current ->
                    current.copy(
                        savingAnswer = false,
                        messages = current.messages.map { item ->
                            if (item.id == messageId) item.copy(savedNoteId = note.id) else item
                        },
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        savingAnswer = false,
                        answerSaveFailure = AgentFailure.SAVE_FAILED,
                    )
                }
            }
        }
    }

    fun clearConversation() {
        cancelActiveRun()
        runtime.reset()
        nextMessageId = 1
        _uiState.update {
            it.copy(
                currentSessionId = null,
                messages = emptyList(),
                running = false,
                showModelSheet = false,
                showHistorySheet = false,
                showSkillsSheet = false,
            )
        }
    }

    override fun onCleared() {
        runtime.cancelActiveLocal()
        runJob?.cancel()
        runtime.close()
    }

    private suspend fun applyModels(inputs: ModelInputs) {
        val (localOptions, hasHttpLocalOption) = withContext(Dispatchers.IO) {
            val bundled = inputs.installedLocal.map { installed ->
                val efforts = if (localEngine.supportsThinking(installed.id)) {
                    ThinkingEffort.entries
                } else {
                    listOf(ThinkingEffort.OFF)
                }
                AgentModelOption(
                    connectionId = ON_DEVICE_CONNECTION_ID,
                    connectionName = "",
                    preset = null,
                    modelId = installed.id,
                    displayName = installed.name?.takeIf { it.isNotBlank() }.orEmpty(),
                    efforts = efforts,
                    isLocal = true,
                )
            }
            val inference = inputs.localHttp?.inference?.takeIf { it.isConfigured }
            val httpOption = inference?.let { config ->
                val modelId = config.resolvedModelId
                val efforts = if (localEngine.supportsThinking(modelId)) {
                    ThinkingEffort.entries
                } else {
                    listOf(ThinkingEffort.OFF)
                }
                AgentModelOption(
                    connectionId = ON_DEVICE_CONNECTION_ID,
                    connectionName = "",
                    preset = null,
                    modelId = modelId,
                    displayName = modelId,
                    efforts = efforts,
                    isLocal = true,
                )
            }
            (bundled + listOfNotNull(httpOption)) to (httpOption != null)
        }
        val clearedHttpLocal = hadLocalHttpOption && !hasHttpLocalOption
        if (hasHttpLocalOption) {
            hadLocalHttpOption = true
        } else if (clearedHttpLocal) {
            hadLocalHttpOption = false
        }
        val remoteOptions = inputs.connections.flatMap { connection ->
            connection.enabledModels.map { model ->
                AgentModelOption(
                    connectionId = connection.id,
                    connectionName = connection.name,
                    preset = connection.preset,
                    modelId = model.id,
                    displayName = model.id,
                    efforts = ThinkingCapabilities.effortsFor(connection.protocol, model.id),
                    isLocal = false,
                )
            }
        }
        val models = localOptions + remoteOptions
        val option = inputs.choice?.let { selected ->
            models.firstOrNull {
                it.connectionId == selected.connectionId && it.modelId == selected.modelId
            }
        }
        if (clearedHttpLocal && inputs.choice?.isLocal == true && option == null) {
            repository.selectModel(null)
        }
        val selection = option?.let { matched ->
            AgentModelSelection(
                connectionId = matched.connectionId,
                connectionName = matched.connectionName,
                preset = matched.preset,
                modelId = matched.modelId,
                displayName = matched.displayName,
                effort = ThinkingCapabilities.clampEffort(inputs.choice.effort, matched.efforts),
                efforts = matched.efforts,
                isLocal = matched.isLocal,
            )
        }
        _uiState.update { current ->
            current.copy(
                loaded = inputs.loaded,
                models = models,
                selection = selection,
            )
        }
    }

    private suspend fun refreshSessions(vaultId: VaultId?) {
        val sessions = if (vaultId == null) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { runtime.listSessions(vaultId) }
        }
        _uiState.update { it.copy(sessions = sessions) }
    }

    private suspend fun refreshSkills(vault: Vault?) {
        val skills = withContext(Dispatchers.IO) { runtime.listSkills(vault) }
        _uiState.update { it.copy(skills = skills) }
    }

    private fun invalidateConversation() {
        cancelActiveRun()
        runtime.reset()
        nextMessageId = 1
        _uiState.update {
            it.copy(
                currentSessionId = null,
                messages = emptyList(),
                running = false,
                showModelSheet = false,
                showHistorySheet = false,
                showSkillsSheet = false,
            )
        }
    }

    private fun cancelActiveRun() {
        runtime.cancelActiveLocal()
        runJob?.cancel()
        runJob = null
    }

    private fun flushBuffered(messageId: Long, buffer: StreamingReplyBuffer) {
        val snapshot = buffer.snapshotIfDirty() ?: return
        val (text, thinking) = snapshot
        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { message ->
                    if (message.id != messageId) {
                        message
                    } else {
                        message.copy(text = text, thinking = thinking)
                    }
                },
            )
        }
    }

    private fun startTool(
        messageId: Long,
        update: AgentRunUpdate.ToolStarted,
        buffer: StreamingReplyBuffer,
    ) {
        val pending = buffer.snapshotIfDirty()
        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { message ->
                    if (message.id != messageId) {
                        message
                    } else {
                        val updated = if (pending != null) {
                            message.copy(text = pending.first, thinking = pending.second)
                        } else {
                            message
                        }
                        if (updated.tools.none { it.id == update.id }) {
                            updated.copy(
                                tools = updated.tools + AgentToolCall(
                                    id = update.id,
                                    name = update.name,
                                    argumentsJson = update.argumentsJson,
                                ),
                            )
                        } else {
                            updated
                        }
                    }
                },
            )
        }
    }

    private fun finishTool(
        messageId: Long,
        update: AgentRunUpdate.ToolFinished,
        buffer: StreamingReplyBuffer,
    ) {
        val pending = buffer.snapshotIfDirty()
        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { message ->
                    if (message.id != messageId) return@map message
                    val calls = message.tools.toMutableList()
                    val byId = update.id?.let { id -> calls.indexOfFirst { it.id == id } } ?: -1
                    val index = if (byId >= 0) {
                        byId
                    } else {
                        calls.indexOfLast { it.isRunning && it.name == update.name }
                    }
                    val status = if (update.failed) AgentToolStatus.FAILED else AgentToolStatus.SUCCEEDED
                    if (index >= 0) {
                        calls[index] = calls[index].copy(output = update.output, status = status)
                    } else {
                        calls += AgentToolCall(
                            id = update.id?.takeIf { it.isNotBlank() } ?: "result:${update.name}",
                            name = update.name,
                            argumentsJson = "{}",
                            output = update.output,
                            status = status,
                        )
                    }
                    message.copy(
                        text = pending?.first ?: message.text,
                        thinking = pending?.second ?: message.thinking,
                        tools = calls,
                    )
                },
            )
        }
    }

    private class StreamingReplyBuffer {
        private val lock = Any()
        private val textBuffer = StringBuilder()
        private val thinkingBuffer = StringBuilder()
        private var dirty = false

        fun appendText(chunk: String) {
            if (chunk.isEmpty()) return
            synchronized(lock) {
                textBuffer.append(chunk)
                dirty = true
            }
        }

        fun appendThinking(chunk: String) {
            if (chunk.isEmpty()) return
            synchronized(lock) {
                thinkingBuffer.append(chunk)
                dirty = true
            }
        }

        fun snapshotIfDirty(): Pair<String, String>? = synchronized(lock) {
            if (!dirty) return null
            dirty = false
            textBuffer.toString() to thinkingBuffer.toString()
        }

        fun snapshot(): Pair<String, String> = synchronized(lock) {
            dirty = false
            textBuffer.toString() to thinkingBuffer.toString()
        }
    }

    private data class ModelInputs(
        val connections: List<ProviderConnection>,
        val installedLocal: List<InstalledLocalModel>,
        val localHttp: LocalHttpAiSettings?,
        val choice: AgentModelChoice?,
        val loaded: Boolean,
    )

    companion object {
        const val STREAM_FLUSH_INTERVAL_MS = 50L

        fun factory(
            repository: AgentProviderRepository,
            localModels: LocalModelRepository?,
            localEngine: LocalInferenceRuntime,
            runtimeFactory: () -> AgentRuntime,
            vaults: VaultRepository,
            notes: NoteStore,
            localHttpAiSettings: Flow<LocalHttpAiSettings>? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                AgentViewModel(
                    repository = repository,
                    localModels = localModels,
                    localEngine = localEngine,
                    runtime = runtimeFactory(),
                    vaults = vaults,
                    notes = notes,
                    localHttpAiSettings = localHttpAiSettings,
                )
            }
        }
    }
}

package com.example.looma.feature.agent.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.agent.data.AdkAgentRuntime
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentRunUpdate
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
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ThinkingCapabilities
import com.example.looma.feature.agent.domain.ThinkingEffort
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class AgentViewModel(
    private val repository: AgentProviderRepository,
    private val runtime: AdkAgentRuntime,
    private val vaults: VaultRepository,
    private val notes: NoteStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AgentUiState())
    val uiState: StateFlow<AgentUiState> = _uiState.asStateFlow()

    private var runJob: Job? = null
    private var nextMessageId = 1L
    private var activeVaultId: VaultId? = null

    init {
        viewModelScope.launch {
            combine(repository.connections, repository.selection, repository.loaded) { connections, choice, loaded ->
                Triple(connections, choice, loaded)
            }.collect { (connections, choice, loaded) ->
                applyRepository(connections, choice, loaded)
            }
        }
        viewModelScope.launch {
            var initialized = false
            vaults.currentVault.collect { vault ->
                val currentVaultId = vault?.id
                _uiState.update { current ->
                    current.copy(vaultName = vault?.let { File(it.rootPath).name }.orEmpty())
                }
                if (initialized && activeVaultId != currentVaultId) {
                    invalidateConversation()
                }
                activeVaultId = currentVaultId
                initialized = true
            }
        }
    }

    fun openModelSheet() {
        if (_uiState.value.running) return
        _uiState.update { it.copy(showModelSheet = true) }
    }

    fun dismissModelSheet() {
        _uiState.update { it.copy(showModelSheet = false) }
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
            try {
                val connection = repository.connectionById(selection.connectionId)
                    ?: throw ModelRequestException(AgentFailure.INVALID_CONFIGURATION)
                runtime.run(
                    prompt = text,
                    connection = connection,
                    modelId = selection.modelId,
                    effort = selection.effort,
                    onUpdate = { update ->
                        when (update) {
                            is AgentRunUpdate.Text -> appendAssistantText(assistantId, update.text)
                            is AgentRunUpdate.Thinking -> appendAssistantThinking(assistantId, update.text)
                            is AgentRunUpdate.ToolStarted -> startTool(assistantId, update)
                            is AgentRunUpdate.ToolFinished -> finishTool(assistantId, update)
                        }
                    },
                )
                _uiState.update { current ->
                    current.copy(
                        messages = current.messages.map { message ->
                            if (message.id != assistantId) {
                                message
                            } else {
                                val finalized = message.copy(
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
            } catch (cancel: CancellationException) {
                _uiState.update { current ->
                    current.copy(
                        messages = current.messages.map { message ->
                            if (message.id == assistantId) {
                                message.copy(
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
                val failure = error.toAgentFailure()
                _uiState.update { current ->
                    current.copy(
                        messages = current.messages.map { message ->
                            if (message.id == assistantId) {
                                message.copy(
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
                runJob = null
                _uiState.update { it.copy(running = false) }
            }
        }
    }

    fun cancelResponse() {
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
        _uiState.update { it.copy(messages = emptyList(), running = false, showModelSheet = false) }
    }

    override fun onCleared() {
        runJob?.cancel()
        runtime.close()
    }

    private fun applyRepository(
        connections: List<ProviderConnection>,
        choice: AgentModelChoice?,
        loaded: Boolean,
    ) {
        val models = connections.flatMap { connection ->
            connection.enabledModels.map { model ->
                AgentModelOption(
                    connectionId = connection.id,
                    connectionName = connection.name,
                    preset = connection.preset,
                    modelId = model.id,
                    efforts = ThinkingCapabilities.effortsFor(connection.protocol, model.id),
                )
            }
        }
        val option = choice?.let { selected ->
            models.firstOrNull {
                it.connectionId == selected.connectionId && it.modelId == selected.modelId
            }
        }
        val selection = option?.let { matched ->
            AgentModelSelection(
                connectionId = matched.connectionId,
                connectionName = matched.connectionName,
                preset = matched.preset,
                modelId = matched.modelId,
                effort = ThinkingCapabilities.clampEffort(choice?.effort, matched.efforts),
                efforts = matched.efforts,
            )
        }
        _uiState.update { current ->
            current.copy(
                loaded = loaded,
                models = models,
                selection = selection,
            )
        }
    }

    private fun invalidateConversation() {
        cancelActiveRun()
        runtime.reset()
        nextMessageId = 1
        _uiState.update { it.copy(messages = emptyList(), running = false, showModelSheet = false) }
    }

    private fun cancelActiveRun() {
        runJob?.cancel()
        runJob = null
    }

    private fun appendAssistantText(messageId: Long, chunk: String) {
        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { message ->
                    if (message.id != messageId) {
                        message
                    } else {
                        val combined = if (message.text.isBlank()) chunk else message.text + "\n" + chunk
                        message.copy(text = combined)
                    }
                },
            )
        }
    }

    private fun appendAssistantThinking(messageId: Long, chunk: String) {
        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { message ->
                    if (message.id != messageId) {
                        message
                    } else {
                        val combined = if (message.thinking.isBlank()) chunk else message.thinking + "\n" + chunk
                        message.copy(thinking = combined)
                    }
                },
            )
        }
    }

    private fun startTool(messageId: Long, update: AgentRunUpdate.ToolStarted) {
        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { message ->
                    if (message.id == messageId && message.tools.none { it.id == update.id }) {
                        message.copy(
                            tools = message.tools + AgentToolCall(
                                id = update.id,
                                name = update.name,
                                argumentsJson = update.argumentsJson,
                            ),
                        )
                    } else {
                        message
                    }
                },
            )
        }
    }

    private fun finishTool(messageId: Long, update: AgentRunUpdate.ToolFinished) {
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
                    message.copy(tools = calls)
                },
            )
        }
    }

    companion object {
        fun factory(
            repository: AgentProviderRepository,
            runtime: AdkAgentRuntime,
            vaults: VaultRepository,
            notes: NoteStore,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { AgentViewModel(repository, runtime, vaults, notes) }
        }
    }
}

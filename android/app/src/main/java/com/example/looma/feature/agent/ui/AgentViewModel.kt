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
import com.example.looma.feature.agent.data.AgentRunUpdate
import com.example.looma.feature.agent.data.AgentPreferences
import com.example.looma.feature.agent.data.AgentSettings
import com.example.looma.feature.agent.data.toAgentFailure
import com.example.looma.feature.agent.domain.AgentConfigError
import com.example.looma.feature.agent.domain.AgentConfigSummary
import com.example.looma.feature.agent.domain.AgentConfigValidation
import com.example.looma.feature.agent.domain.AgentConfigValidator
import com.example.looma.feature.agent.domain.AgentCredentials
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.AgentMessage
import com.example.looma.feature.agent.domain.AgentMessageRole
import com.example.looma.feature.agent.domain.AgentTestPhase
import com.example.looma.feature.agent.domain.AgentTestStatus
import com.example.looma.feature.agent.domain.AgentToolCall
import com.example.looma.feature.agent.domain.AgentToolStatus
import com.example.looma.feature.agent.domain.AgentUiState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class AgentViewModel(
    private val preferences: AgentPreferences,
    private val runtime: AdkAgentRuntime,
    vaults: VaultRepository,
    private val notes: NoteStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AgentUiState())
    val uiState: StateFlow<AgentUiState> = _uiState.asStateFlow()

    private var runJob: Job? = null
    private var testJob: Job? = null
    private var nextMessageId = 1L

    init {
        viewModelScope.launch {
            preferences.settings.collect(::applySettings)
        }
        viewModelScope.launch {
            var initialized = false
            var previousVaultId: VaultId? = null
            vaults.currentVault.collect { vault ->
                val currentVaultId = vault?.id
                _uiState.update { current ->
                    current.copy(vaultName = vault?.let { File(it.rootPath).name }.orEmpty())
                }
                if (initialized && previousVaultId != currentVaultId) {
                    invalidateConversation()
                }
                previousVaultId = currentVaultId
                initialized = true
            }
        }
    }

    fun openConfiguration() {
        if (_uiState.value.running) return
        _uiState.update {
            it.copy(
                showConfiguration = true,
                configError = null,
                test = AgentTestStatus(),
            )
        }
    }

    fun dismissConfiguration() {
        if (_uiState.value.saving) return
        cancelTest()
        _uiState.update {
            it.copy(
                showConfiguration = false,
                configError = null,
                test = AgentTestStatus(),
            )
        }
    }

    fun resetTest() {
        cancelTest()
        _uiState.update {
            it.copy(
                configError = null,
                test = AgentTestStatus(),
            )
        }
    }

    fun testConnection(baseUrl: String, model: String, apiKey: String) {
        if (_uiState.value.saving || _uiState.value.test.phase == AgentTestPhase.TESTING) return
        cancelTest()
        viewModelScope.launch {
            val resolved = resolveCredentials(baseUrl, model, apiKey)
            if (resolved is CredentialResolution.Invalid) {
                _uiState.update {
                    it.copy(configError = resolved.error, test = AgentTestStatus())
                }
                return@launch
            }
            val credentials = (resolved as CredentialResolution.Ready).credentials
            _uiState.update {
                it.copy(
                    configError = null,
                    test = AgentTestStatus(AgentTestPhase.TESTING),
                )
            }
            testJob = launch {
                try {
                    runtime.testConnection(credentials)
                    _uiState.update { it.copy(test = AgentTestStatus(AgentTestPhase.SUCCEEDED)) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Throwable) {
                    _uiState.update {
                        it.copy(
                            test = AgentTestStatus(
                                phase = AgentTestPhase.FAILED,
                                failure = error.toAgentFailure(),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun saveConfiguration(baseUrl: String, model: String, apiKey: String) {
        val state = _uiState.value
        if (state.saving || state.running) return
        cancelTest()
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, configError = null, test = AgentTestStatus()) }
            try {
                val resolved = resolveCredentials(baseUrl, model, apiKey)
                if (resolved is CredentialResolution.Invalid) {
                    _uiState.update { it.copy(saving = false, configError = resolved.error) }
                    return@launch
                }
                val credentials = (resolved as CredentialResolution.Ready).credentials
                preferences.save(credentials.baseUrl, credentials.model, credentials.apiKey)
                cancelActiveRun()
                runtime.reset()
                nextMessageId = 1
                _uiState.update {
                    it.copy(
                        saving = false,
                        showConfiguration = false,
                        configError = null,
                        test = AgentTestStatus(),
                        messages = emptyList(),
                        running = false,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        configError = AgentConfigError.STORAGE_ERROR,
                        test = AgentTestStatus(),
                    )
                }
            }
        }
    }

    fun forgetConfiguration() {
        val state = _uiState.value
        if (state.saving || state.running) return
        cancelTest()
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, configError = null, test = AgentTestStatus()) }
            try {
                preferences.clear()
                cancelActiveRun()
                runtime.reset()
                nextMessageId = 1
                _uiState.update {
                    it.copy(
                        saving = false,
                        showConfiguration = false,
                        configError = null,
                        test = AgentTestStatus(),
                        messages = emptyList(),
                        running = false,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(saving = false, configError = AgentConfigError.STORAGE_ERROR)
                }
            }
        }
    }

    fun send(prompt: String) {
        startRun(prompt.trim(), appendUserMessage = true)
    }

    fun retryLast() {
        val state = _uiState.value
        if (state.running || state.savingAnswer || !state.loaded || !state.config.isConfigured) return
        val last = state.messages.lastOrNull() ?: return
        if (last.role != AgentMessageRole.ASSISTANT) return
        val prompt = state.messages.dropLast(1).lastOrNull { it.role == AgentMessageRole.USER }?.text ?: return
        _uiState.update { it.copy(messages = it.messages.dropLast(1)) }
        startRun(prompt, appendUserMessage = false)
    }

    private fun startRun(prompt: String, appendUserMessage: Boolean) {
        val text = prompt.trim()
        val state = _uiState.value
        if (text.isEmpty() || state.running || state.savingAnswer || !state.loaded || !state.config.isConfigured) return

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
                val settings = preferences.current()
                val apiKey = settings.apiKey
                if (!settings.isConfigured || apiKey == null) {
                    throw IllegalStateException("Agent configuration is unavailable")
                }
                runtime.run(
                    prompt = text,
                    credentials = AgentCredentials(settings.baseUrl, settings.model, apiKey),
                    onUpdate = { update ->
                        when (update) {
                            is AgentRunUpdate.Text -> appendAssistantText(assistantId, update.text)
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
        _uiState.update { it.copy(messages = emptyList(), running = false) }
    }

    override fun onCleared() {
        testJob?.cancel()
        runJob?.cancel()
        runtime.close()
    }

    private fun applySettings(settings: AgentSettings) {
        val summary = AgentConfigSummary(
            baseUrl = settings.baseUrl,
            model = settings.model,
            hasApiKey = settings.apiKey != null,
            apiKeyUnavailable = settings.keyUnavailable,
        )
        val previous = _uiState.value
        val changed = previous.loaded && previous.config != summary
        if (changed) {
            cancelTest()
            cancelActiveRun()
            runtime.reset()
            nextMessageId = 1
        }
        _uiState.update { current ->
            current.copy(
                loaded = settings.isLoaded,
                config = summary,
                messages = if (changed) emptyList() else current.messages,
                running = if (changed) false else current.running,
                savingAnswer = if (changed) false else current.savingAnswer,
                answerSaveFailure = if (changed) null else current.answerSaveFailure,
                showConfiguration = if (changed && !summary.isConfigured) false else current.showConfiguration,
                configError = if (changed) null else current.configError,
                test = if (changed) AgentTestStatus() else current.test,
            )
        }
    }

    private fun invalidateConversation() {
        cancelActiveRun()
        runtime.reset()
        nextMessageId = 1
        _uiState.update { it.copy(messages = emptyList(), running = false) }
    }

    private fun cancelTest() {
        testJob?.cancel()
        testJob = null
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
                        val combined = if (message.text.isBlank()) chunk else message.text + "\n\n" + chunk
                        message.copy(text = combined)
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

    private suspend fun resolveCredentials(
        baseUrlInput: String,
        modelInput: String,
        apiKeyInput: String,
    ): CredentialResolution {
        val normalized = when (val result = AgentConfigValidator.validate(baseUrlInput, modelInput)) {
            is AgentConfigValidation.Invalid -> return CredentialResolution.Invalid(result.error)
            is AgentConfigValidation.Valid -> result
        }
        val suppliedKey = apiKeyInput.trim()
        val apiKey = if (suppliedKey.isNotEmpty()) {
            AgentConfigValidator.apiKeyError(suppliedKey)?.let { return CredentialResolution.Invalid(it) }
            suppliedKey
        } else {
            val existing = preferences.current()
            existing.apiKey?.takeIf { existing.baseUrl == normalized.baseUrl }
                ?: return CredentialResolution.Invalid(AgentConfigError.API_KEY_REQUIRED)
        }
        return CredentialResolution.Ready(
            AgentCredentials(normalized.baseUrl, normalized.model, apiKey),
        )
    }

    private sealed interface CredentialResolution {
        data class Ready(val credentials: AgentCredentials) : CredentialResolution

        data class Invalid(val error: AgentConfigError) : CredentialResolution
    }

    companion object {
        fun factory(
            preferences: AgentPreferences,
            runtime: AdkAgentRuntime,
            vaults: VaultRepository,
            notes: NoteStore,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { AgentViewModel(preferences, runtime, vaults, notes) }
        }
    }
}

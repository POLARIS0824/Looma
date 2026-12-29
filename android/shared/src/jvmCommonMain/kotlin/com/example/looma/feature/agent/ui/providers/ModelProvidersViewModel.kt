package com.example.looma.feature.agent.ui.providers

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.LocalAiCapabilities
import com.example.looma.core.localmodel.LocalHttpAiSettingsPort
import com.example.looma.core.localmodel.LocalHttpInferenceConfig
import com.example.looma.core.ui.picker.PickedDocumentHandle
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.local.LocalModelManagementPort
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.domain.AgentModelChoice
import com.example.looma.feature.agent.domain.LocalImportState
import com.example.looma.feature.agent.domain.LocalModelEntry
import com.example.looma.feature.agent.domain.ON_DEVICE_CONNECTION_ID
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ThinkingEffort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class LocalHttpTestStatus(
    val ok: Boolean,
    val message: String,
)

@Immutable
data class LocalHttpInferenceUiState(
    val saved: LocalHttpInferenceConfig = LocalHttpInferenceConfig(),
    val testing: Boolean = false,
    val saving: Boolean = false,
    val testStatus: LocalHttpTestStatus? = null,
    val savedNotice: Boolean = false,
    val saveFailed: Boolean = false,
)

@Immutable
data class ModelProvidersUiState(
    val loaded: Boolean = false,
    val localModelsSupported: Boolean = false,
    val localModels: List<LocalModelEntry> = emptyList(),
    val localImport: LocalImportState = LocalImportState.Idle,
    val selectedLocalModelId: String? = null,
    val httpInferenceSupported: Boolean = false,
    val httpInference: LocalHttpInferenceUiState = LocalHttpInferenceUiState(),
    val connections: List<ProviderConnection> = emptyList(),
)

class ModelProvidersViewModel(
    private val repository: AgentProviderRepository,
    private val localModels: LocalModelRepository?,
    private val localEngine: LocalModelManagementPort?,
    localAiCapabilities: LocalAiCapabilities = LocalAiCapabilities(),
    private val localHttpAiSettings: LocalHttpAiSettingsPort? = null,
) : ViewModel() {
    private val localImport = MutableStateFlow(LocalImportState.Idle)
    private val localModelsSupported =
        localAiCapabilities.bundledModelDownloads && localModels != null && localEngine != null
    private val httpInferenceSupported =
        localAiCapabilities.httpInferenceEndpoint && localHttpAiSettings != null

    private val initialInference = localHttpAiSettings?.currentSettings()?.inference ?: LocalHttpInferenceConfig()
    private var hydratedHttpInference = initialInference.isConfigured

    val localInferenceBaseUrl = TextFieldState(initialInference.baseUrl)
    val localInferenceModelId = TextFieldState(initialInference.modelIdOverride)
    val localInferenceApiKey = TextFieldState(initialInference.apiKey)
    val localInferenceThinkingModels = TextFieldState(initialInference.thinkingModels)

    private val httpInferenceState = MutableStateFlow(
        LocalHttpInferenceUiState(saved = initialInference),
    )

    init {
        if (httpInferenceSupported && localHttpAiSettings != null) {
            viewModelScope.launch {
                localHttpAiSettings.settings
                    .map { it.inference }
                    .distinctUntilChanged()
                    .collect { stored ->
                        val untouched = !hydratedHttpInference &&
                            localInferenceBaseUrl.text.isEmpty() &&
                            localInferenceModelId.text.isEmpty() &&
                            localInferenceApiKey.text.isEmpty() &&
                            localInferenceThinkingModels.text.isEmpty()
                        if (untouched && stored != LocalHttpInferenceConfig()) {
                            hydratedHttpInference = true
                            localInferenceBaseUrl.setTextAndPlaceCursorAtEnd(stored.baseUrl)
                            localInferenceModelId.setTextAndPlaceCursorAtEnd(stored.modelIdOverride)
                            localInferenceApiKey.setTextAndPlaceCursorAtEnd(stored.apiKey)
                            localInferenceThinkingModels.setTextAndPlaceCursorAtEnd(stored.thinkingModels)
                        } else if (stored.isConfigured) {
                            hydratedHttpInference = true
                        }
                        httpInferenceState.update { it.copy(saved = stored) }
                    }
            }
        }
    }

    private val baseState = combine(
        repository.loaded,
        repository.connections,
        repository.selection,
        localModels?.entries ?: flowOf(emptyList()),
        localImport,
    ) { loaded, connections, selection, entries, importState ->
        ModelProvidersUiState(
            loaded = loaded,
            localModelsSupported = localModelsSupported,
            localModels = entries,
            localImport = importState,
            selectedLocalModelId = selection?.takeIf { it.isLocal }?.modelId,
            httpInferenceSupported = httpInferenceSupported,
            connections = connections,
        )
    }

    val uiState: StateFlow<ModelProvidersUiState> = combine(
        baseState,
        httpInferenceState,
    ) { base, httpInference ->
        base.copy(httpInference = httpInference)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ModelProvidersUiState(
            localModelsSupported = localModelsSupported,
            httpInferenceSupported = httpInferenceSupported,
            httpInference = httpInferenceState.value,
        ),
    )

    fun selectLocalModel(id: String) {
        repository.selectModel(
            AgentModelChoice(
                connectionId = ON_DEVICE_CONNECTION_ID,
                modelId = id,
                effort = ThinkingEffort.OFF,
            ),
        )
    }

    fun testLocalHttpInference() {
        val port = localHttpAiSettings ?: return
        if (!httpInferenceSupported || httpInferenceState.value.testing) return
        val draft = draftHttpInference()
        httpInferenceState.update {
            it.copy(
                testing = true,
                testStatus = null,
                savedNotice = false,
                saveFailed = false,
            )
        }
        viewModelScope.launch {
            try {
                val result = port.testInference(draft)
                httpInferenceState.update { state ->
                    result.fold(
                        onSuccess = { message ->
                            state.copy(
                                testing = false,
                                testStatus = LocalHttpTestStatus(ok = true, message = message),
                            )
                        },
                        onFailure = { error ->
                            state.copy(
                                testing = false,
                                testStatus = LocalHttpTestStatus(
                                    ok = false,
                                    message = error.message.orEmpty(),
                                ),
                            )
                        },
                    )
                }
            } catch (cancel: CancellationException) {
                httpInferenceState.update { it.copy(testing = false) }
                throw cancel
            }
        }
    }

    fun saveLocalHttpInference() {
        val port = localHttpAiSettings ?: return
        if (!httpInferenceSupported || httpInferenceState.value.saving) return
        val draft = draftHttpInference()
        hydratedHttpInference = true
        httpInferenceState.update {
            it.copy(
                saving = true,
                savedNotice = false,
                saveFailed = false,
            )
        }
        viewModelScope.launch {
            try {
                port.saveInference(draft)
                val current = repository.selection.value
                if (current != null && current.isLocal) {
                    if (!draft.isConfigured) {
                        repository.selectModel(null)
                    } else if (current.modelId != draft.resolvedModelId) {
                        selectLocalModel(draft.resolvedModelId)
                    }
                }
                httpInferenceState.update {
                    it.copy(
                        saved = draft,
                        saving = false,
                        savedNotice = true,
                        saveFailed = false,
                    )
                }
            } catch (cancel: CancellationException) {
                httpInferenceState.update { it.copy(saving = false) }
                throw cancel
            } catch (_: Exception) {
                httpInferenceState.update {
                    it.copy(
                        saving = false,
                        savedNotice = false,
                        saveFailed = true,
                    )
                }
            }
        }
    }

    fun selectLocalHttpInference() {
        val saved = httpInferenceState.value.saved
        if (!httpInferenceSupported || !saved.isConfigured) return
        selectLocalModel(saved.resolvedModelId)
    }

    fun downloadLocal(id: String) {
        val repo = localModels ?: return
        viewModelScope.launch {
            runCatching { repo.download(id) }
        }
    }

    fun cancelDownloadLocal(id: String) {
        val repo = localModels ?: return
        viewModelScope.launch {
            runCatching { repo.cancelDownload(id) }
        }
    }

    fun deleteLocal(id: String) {
        val repo = localModels ?: return
        val engine = localEngine ?: return
        viewModelScope.launch {
            val file = repo.fileForId(id)
            engine.releaseIfUsing(file)
            repo.delete(id)
            val current = repository.selection.value
            if (current != null && current.isLocal && current.modelId == id) {
                repository.selectModel(null)
            }
        }
    }

    fun importLocal(document: PickedDocumentHandle) {
        val engine = localEngine ?: return
        if (localImport.value == LocalImportState.Running) return
        localImport.value = LocalImportState.Running
        viewModelScope.launch {
            try {
                engine.importFromDocument(document)
                localImport.value = LocalImportState.Idle
                selectLocalModel(LocalModelRepository.IMPORTED_MODEL_ID)
            } catch (cancel: CancellationException) {
                localImport.value = LocalImportState.Idle
                throw cancel
            } catch (_: Throwable) {
                localImport.value = LocalImportState.Failed
            }
        }
    }

    private fun draftHttpInference(): LocalHttpInferenceConfig = LocalHttpInferenceConfig(
        baseUrl = localInferenceBaseUrl.text.toString().trim(),
        apiKey = localInferenceApiKey.text.toString().trim(),
        modelIdOverride = localInferenceModelId.text.toString().trim(),
        thinkingModels = localInferenceThinkingModels.text.toString().trim(),
    )

    companion object {
        fun factory(
            repository: AgentProviderRepository,
            localModels: LocalModelRepository?,
            localEngine: LocalModelManagementPort?,
            localAiCapabilities: LocalAiCapabilities = LocalAiCapabilities(),
            localHttpAiSettings: LocalHttpAiSettingsPort? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ModelProvidersViewModel(
                    repository = repository,
                    localModels = localModels,
                    localEngine = localEngine,
                    localAiCapabilities = localAiCapabilities,
                    localHttpAiSettings = localHttpAiSettings,
                )
            }
        }
    }
}

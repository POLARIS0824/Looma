package com.example.looma.feature.search.ui.settings

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.LocalAiCapabilities
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalHttpAiSettingsPort
import com.example.looma.core.localmodel.LocalHttpEmbeddingConfig
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class SemanticHttpTestStatus(
    val ok: Boolean,
    val message: String,
)

@Immutable
data class LocalHttpEmbeddingUiState(
    val saved: LocalHttpEmbeddingConfig = LocalHttpEmbeddingConfig(),
    val testing: Boolean = false,
    val saving: Boolean = false,
    val testStatus: SemanticHttpTestStatus? = null,
    val savedNotice: Boolean = false,
    val saveFailed: Boolean = false,
)

class SemanticSearchSettingsViewModel(
    private val repository: SemanticSearchRepository,
    localAiCapabilities: LocalAiCapabilities = LocalAiCapabilities(),
    private val localHttpAiSettings: LocalHttpAiSettingsPort? = null,
) : ViewModel() {
    val supported: Boolean = repository.supported
    val bundledModelDownloads: Boolean = localAiCapabilities.bundledModelDownloads
    val httpEmbeddingSupported: Boolean =
        localAiCapabilities.httpEmbeddingEndpoint && localHttpAiSettings != null

    private val initialEmbedding = localHttpAiSettings?.currentSettings()?.embedding ?: LocalHttpEmbeddingConfig()
    private var hydratedHttpEmbedding = initialEmbedding.isConfigured

    val embeddingBaseUrl = TextFieldState(initialEmbedding.baseUrl)
    val embeddingModelId = TextFieldState(initialEmbedding.modelId)
    val embeddingApiKey = TextFieldState(initialEmbedding.apiKey)
    val embeddingDimensions = TextFieldState(initialEmbedding.dimensions.toString())

    private val _httpEmbedding = MutableStateFlow(
        LocalHttpEmbeddingUiState(saved = initialEmbedding),
    )
    val httpEmbedding: StateFlow<LocalHttpEmbeddingUiState> = _httpEmbedding.asStateFlow()

    val model = SemanticSettingsOperation(
        viewModelScope,
        repository.modelState,
        enqueue = if (bundledModelDownloads) repository::enqueueModelDownload else ({}),
        cancel = repository::cancelModelDownload,
        delete = if (bundledModelDownloads) repository::deleteModel else null,
    )
    val index = SemanticSettingsOperation(
        viewModelScope,
        repository.indexState,
        enqueue = repository::enqueueIndex,
        cancel = repository::cancelIndex,
    )

    init {
        if (httpEmbeddingSupported && localHttpAiSettings != null) {
            viewModelScope.launch {
                localHttpAiSettings.settings
                    .map { it.embedding }
                    .distinctUntilChanged()
                    .collect { stored ->
                        val untouched = !hydratedHttpEmbedding &&
                            embeddingBaseUrl.text.isEmpty() &&
                            embeddingModelId.text.isEmpty() &&
                            embeddingApiKey.text.isEmpty() &&
                            embeddingDimensions.text.toString() == EmbeddingRuntime.DIMENSIONS.toString()
                        if (untouched && stored != LocalHttpEmbeddingConfig()) {
                            hydratedHttpEmbedding = true
                            embeddingBaseUrl.setTextAndPlaceCursorAtEnd(stored.baseUrl)
                            embeddingModelId.setTextAndPlaceCursorAtEnd(stored.modelId)
                            embeddingApiKey.setTextAndPlaceCursorAtEnd(stored.apiKey)
                            embeddingDimensions.setTextAndPlaceCursorAtEnd(stored.dimensions.toString())
                        } else if (stored.isConfigured) {
                            hydratedHttpEmbedding = true
                        }
                        _httpEmbedding.update { it.copy(saved = stored) }
                    }
            }
        }
    }

    fun testEmbeddingEndpoint() {
        val port = localHttpAiSettings ?: return
        if (!httpEmbeddingSupported || _httpEmbedding.value.testing) return
        val draft = draftEmbeddingConfig()
        _httpEmbedding.update {
            it.copy(
                testing = true,
                testStatus = null,
                savedNotice = false,
                saveFailed = false,
            )
        }
        viewModelScope.launch {
            try {
                val result = port.testEmbedding(draft)
                result.onSuccess { check ->
                    if (
                        check.dimensions > 0 &&
                        embeddingBaseUrl.text.toString().trim() == draft.baseUrl &&
                        embeddingModelId.text.toString().trim() == draft.modelId
                    ) {
                        hydratedHttpEmbedding = true
                        embeddingDimensions.setTextAndPlaceCursorAtEnd(check.dimensions.toString())
                    }
                }
                _httpEmbedding.update { state ->
                    result.fold(
                        onSuccess = { check ->
                            state.copy(
                                testing = false,
                                testStatus = SemanticHttpTestStatus(ok = true, message = check.message),
                            )
                        },
                        onFailure = { error ->
                            state.copy(
                                testing = false,
                                testStatus = SemanticHttpTestStatus(
                                    ok = false,
                                    message = error.message.orEmpty(),
                                ),
                            )
                        },
                    )
                }
            } catch (cancel: CancellationException) {
                _httpEmbedding.update { it.copy(testing = false) }
                throw cancel
            }
        }
    }

    fun saveEmbeddingEndpoint() {
        val port = localHttpAiSettings ?: return
        if (!httpEmbeddingSupported || _httpEmbedding.value.saving) return
        val draft = draftEmbeddingConfig()
        hydratedHttpEmbedding = true
        _httpEmbedding.update {
            it.copy(
                saving = true,
                savedNotice = false,
                saveFailed = false,
            )
        }
        viewModelScope.launch {
            try {
                port.saveEmbedding(draft)
                repository.notifyModelChanged()
                _httpEmbedding.update {
                    it.copy(
                        saved = draft,
                        saving = false,
                        savedNotice = true,
                        saveFailed = false,
                    )
                }
            } catch (cancel: CancellationException) {
                _httpEmbedding.update { it.copy(saving = false) }
                throw cancel
            } catch (_: Exception) {
                _httpEmbedding.update {
                    it.copy(
                        saving = false,
                        savedNotice = false,
                        saveFailed = true,
                    )
                }
            }
        }
    }

    private fun draftEmbeddingConfig(): LocalHttpEmbeddingConfig = LocalHttpEmbeddingConfig(
        baseUrl = embeddingBaseUrl.text.toString().trim(),
        modelId = embeddingModelId.text.toString().trim(),
        apiKey = embeddingApiKey.text.toString().trim(),
        dimensions = embeddingDimensions.text.toString().trim().toIntOrNull()
            ?.takeIf { it > 0 }
            ?: EmbeddingRuntime.DIMENSIONS,
    )

    companion object {
        fun factory(
            repository: SemanticSearchRepository,
            localAiCapabilities: LocalAiCapabilities = LocalAiCapabilities(),
            localHttpAiSettings: LocalHttpAiSettingsPort? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SemanticSearchSettingsViewModel(
                    repository = repository,
                    localAiCapabilities = localAiCapabilities,
                    localHttpAiSettings = localHttpAiSettings,
                )
            }
        }
    }
}

class SemanticSettingsOperation(
    private val scope: CoroutineScope,
    status: Flow<SemanticWorkState>,
    private val enqueue: suspend () -> Unit,
    private val cancel: suspend () -> Unit,
    private val delete: (suspend () -> Unit)? = null,
) {
    val status = status.stateIn<SemanticWorkState?>(scope, SharingStarted.WhileSubscribed(5_000), null)
    private val _action = MutableStateFlow(SemanticSettingsAction.Idle)
    val action = _action.asStateFlow()

    fun enqueue() = submit(enqueue)
    fun cancel() = submit(cancel)
    fun delete() {
        delete?.let { submit(it) }
    }

    private fun submit(command: suspend () -> Unit) {
        if (_action.value == SemanticSettingsAction.Submitting) return
        _action.value = SemanticSettingsAction.Submitting
        scope.launch {
            try {
                command()
                _action.value = SemanticSettingsAction.Idle
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _action.value = SemanticSettingsAction.Failed
            }
        }
    }
}

enum class SemanticSettingsAction { Idle, Submitting, Failed }

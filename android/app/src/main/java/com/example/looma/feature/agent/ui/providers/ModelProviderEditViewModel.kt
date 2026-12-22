package com.example.looma.feature.agent.ui.providers

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.domain.AgentConfigError
import com.example.looma.feature.agent.domain.AgentConfigValidator
import com.example.looma.feature.agent.domain.ConnectionStatus
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
internal data class ModelProviderEditUiState(
    val saved: Boolean = false,
    val preset: ProviderPreset = ProviderPreset.OPENAI,
    val protocol: ProviderProtocol = ProviderProtocol.OPENAI_CHAT,
    val models: List<ProviderModel> = emptyList(),
    val status: ConnectionStatus = ConnectionStatus.UNCHECKED,
    val keyUnavailable: Boolean = false,
    val error: AgentConfigError? = null,
)

internal class ModelProviderEditViewModel(
    private val repository: AgentProviderRepository,
    connectionId: String?,
) : ViewModel() {
    private val existing = connectionId?.let { repository.connectionById(it) }
    private val initial = existing ?: newDraft(connectionId)
    private val id = initial.id
    private var hydrated = existing != null

    val name = TextFieldState(initial.name)
    val baseUrl = TextFieldState(initial.baseUrl.ifEmpty { initial.preset.defaultBaseUrl })
    val apiKey = TextFieldState(initial.apiKey)
    val manualModel = TextFieldState()

    private val mutable = MutableStateFlow(
        ModelProviderEditUiState(
            saved = existing != null,
            preset = initial.preset,
            protocol = if (initial.preset.selectableProtocol) initial.protocol else initial.preset.protocol,
            models = initial.models,
            status = initial.status,
            keyUnavailable = initial.keyUnavailable,
        ),
    )
    val uiState: StateFlow<ModelProviderEditUiState> = mutable.asStateFlow()

    init {
        viewModelScope.launch {
            repository.connections
                .map { list -> list.firstOrNull { it.id == id } }
                .distinctUntilChanged()
                .collect { stored ->
                    if (stored == null) return@collect
                    val current = mutable.value
                    val untouched = !hydrated &&
                        name.text.isEmpty() &&
                        apiKey.text.isEmpty() &&
                        current.models.isEmpty() &&
                        baseUrl.text.toString() == initial.baseUrl.ifEmpty { initial.preset.defaultBaseUrl }
                    if (untouched) {
                        hydrated = true
                        name.setTextAndPlaceCursorAtEnd(stored.name)
                        baseUrl.setTextAndPlaceCursorAtEnd(stored.baseUrl.ifEmpty { stored.preset.defaultBaseUrl })
                        apiKey.setTextAndPlaceCursorAtEnd(stored.apiKey)
                        mutable.value = current.copy(
                            saved = true,
                            preset = stored.preset,
                            protocol = if (stored.preset.selectableProtocol) stored.protocol else stored.preset.protocol,
                            models = stored.models,
                            status = stored.status,
                            keyUnavailable = stored.keyUnavailable,
                        )
                    } else {
                        hydrated = true
                        mutable.update { state ->
                            val mergedModels = if (state.models.isEmpty()) {
                                stored.models
                            } else {
                                val existingIds = state.models.map { it.id }.toSet()
                                state.models + stored.models.filter { it.id !in existingIds }
                            }
                            state.copy(
                                saved = true,
                                status = stored.status,
                                models = mergedModels,
                                keyUnavailable = stored.keyUnavailable,
                            )
                        }
                    }
                }
        }
    }

    fun selectPreset(preset: ProviderPreset) {
        val currentDefault = mutable.value.preset.defaultBaseUrl
        val currentText = baseUrl.text.toString()
        val nextState = mutable.value.copy(
            preset = preset,
            protocol = if (preset.selectableProtocol) mutable.value.protocol else preset.protocol,
            error = null,
        )
        mutable.value = nextState
        if (currentText.isBlank() || currentText == currentDefault) {
            baseUrl.setTextAndPlaceCursorAtEnd(preset.defaultBaseUrl)
        }
    }

    fun selectProtocol(protocol: ProviderProtocol) {
        if (!mutable.value.preset.selectableProtocol) return
        mutable.update { it.copy(protocol = protocol, error = null) }
    }

    fun setModelEnabled(modelId: String, enabled: Boolean) {
        mutable.update { current ->
            current.copy(models = current.models.map { if (it.id == modelId) it.copy(enabled = enabled) else it })
        }
    }

    fun addManualModel() {
        val modelId = manualModel.text.toString().trim()
        val error = AgentConfigValidator.modelIdError(modelId)
        if (error != null) {
            mutable.update { it.copy(error = error) }
            return
        }
        mutable.update { current ->
            val exists = current.models.any { it.id == modelId }
            current.copy(
                error = null,
                models = if (exists) {
                    current.models.map { if (it.id == modelId) it.copy(enabled = true) else it }
                } else {
                    current.models + ProviderModel(id = modelId, enabled = true)
                },
            )
        }
        manualModel.clearText()
    }

    fun clearError() {
        mutable.update { it.copy(error = null) }
    }

    fun test() {
        val draft = validateDraft() ?: return
        viewModelScope.launch {
            try {
                repository.saveConnection(draft)
                repository.testConnection(id)
            } catch (_: Exception) {
                mutable.update { it.copy(error = AgentConfigError.STORAGE_ERROR) }
            }
        }
    }

    fun fetchModels() {
        val draft = validateDraft() ?: return
        viewModelScope.launch {
            try {
                repository.saveConnection(draft)
                repository.fetchModels(id)
            } catch (_: Exception) {
                mutable.update { it.copy(error = AgentConfigError.STORAGE_ERROR) }
            }
        }
    }

    fun save(onSaved: () -> Unit) {
        val draft = validateDraft() ?: return
        viewModelScope.launch {
            try {
                repository.saveConnection(draft)
                onSaved()
            } catch (_: Exception) {
                mutable.update { it.copy(error = AgentConfigError.STORAGE_ERROR) }
            }
        }
    }

    fun duplicate(copyName: String, onDuplicated: (String) -> Unit) {
        val draft = draft() ?: return
        val copy = draft.copy(
            id = UUID.randomUUID().toString(),
            name = copyName,
            status = ConnectionStatus.UNCHECKED,
            keyUnavailable = false,
        )
        viewModelScope.launch {
            try {
                repository.saveConnection(copy)
                onDuplicated(copy.id)
            } catch (_: Exception) {
                mutable.update { it.copy(error = AgentConfigError.STORAGE_ERROR) }
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            try {
                repository.deleteConnection(id)
                onDeleted()
            } catch (_: Exception) {
                mutable.update { it.copy(error = AgentConfigError.STORAGE_ERROR) }
            }
        }
    }

    private fun validateDraft(): ProviderConnection? {
        val nameError = AgentConfigValidator.nameError(name.text.toString())
        if (nameError != null) {
            mutable.update { it.copy(error = nameError) }
            return null
        }
        val draftConnection = draft()
        if (draftConnection == null) return null
        val keyError = AgentConfigValidator.apiKeyError(apiKey.text.toString())
        if (keyError != null) {
            mutable.update { it.copy(error = keyError) }
            return null
        }
        mutable.update { it.copy(error = null) }
        return draftConnection
    }

    private fun draft(): ProviderConnection? {
        val current = mutable.value
        val rawBaseUrl = baseUrl.text.toString().trim().ifEmpty { current.preset.defaultBaseUrl }
        val (normalizedUrl, urlError) = AgentConfigValidator.normalizeBaseUrl(rawBaseUrl)
        if (normalizedUrl == null) {
            mutable.update { it.copy(error = urlError) }
            return null
        }
        return ProviderConnection(
            id = id,
            name = name.text.toString().trim(),
            preset = current.preset,
            protocol = if (current.preset.selectableProtocol) current.protocol else current.preset.protocol,
            baseUrl = normalizedUrl,
            apiKey = apiKey.text.toString().trim(),
            models = current.models,
            status = current.status,
        )
    }

    private fun newDraft(id: String? = null): ProviderConnection = ProviderConnection(
        id = id ?: UUID.randomUUID().toString(),
        name = "",
        preset = ProviderPreset.OPENAI,
        protocol = ProviderProtocol.OPENAI_CHAT,
        baseUrl = "",
        apiKey = "",
    )

    companion object {
        fun factory(
            repository: AgentProviderRepository,
            connectionId: String?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ModelProviderEditViewModel(repository, connectionId) }
        }
    }
}

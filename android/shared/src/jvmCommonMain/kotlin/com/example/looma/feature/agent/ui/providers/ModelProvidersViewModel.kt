package com.example.looma.feature.agent.ui.providers

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class ModelProvidersUiState(
    val loaded: Boolean = false,
    val localModelsSupported: Boolean = false,
    val localModels: List<LocalModelEntry> = emptyList(),
    val localImport: LocalImportState = LocalImportState.Idle,
    val selectedLocalModelId: String? = null,
    val connections: List<ProviderConnection> = emptyList(),
)

class ModelProvidersViewModel(
    private val repository: AgentProviderRepository,
    private val localModels: LocalModelRepository?,
    private val localEngine: LocalModelManagementPort?,
) : ViewModel() {
    private val localImport = MutableStateFlow(LocalImportState.Idle)
    private val localModelsSupported = localModels != null && localEngine != null

    val uiState: StateFlow<ModelProvidersUiState> = combine(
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
            connections = connections,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ModelProvidersUiState(localModelsSupported = localModelsSupported),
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

    companion object {
        fun factory(
            repository: AgentProviderRepository,
            localModels: LocalModelRepository?,
            localEngine: LocalModelManagementPort?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ModelProvidersViewModel(repository, localModels, localEngine) }
        }
    }
}

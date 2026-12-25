package com.example.looma.feature.agent.ui.providers

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.ui.picker.PickedDocumentHandle
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.local.LocalModelEngineManager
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
internal data class ModelProvidersUiState(
    val loaded: Boolean = false,
    val localModels: List<LocalModelEntry> = emptyList(),
    val localImport: LocalImportState = LocalImportState.Idle,
    val selectedLocalModelId: String? = null,
    val connections: List<ProviderConnection> = emptyList(),
)

internal class ModelProvidersViewModel(
    private val repository: AgentProviderRepository,
    private val localModels: LocalModelRepository,
    private val localEngine: LocalModelEngineManager,
) : ViewModel() {
    private val localImport = MutableStateFlow(LocalImportState.Idle)

    val uiState: StateFlow<ModelProvidersUiState> = combine(
        repository.loaded,
        repository.connections,
        repository.selection,
        localModels.entries,
        localImport,
    ) { loaded, connections, selection, entries, importState ->
        ModelProvidersUiState(
            loaded = loaded,
            localModels = entries,
            localImport = importState,
            selectedLocalModelId = selection?.takeIf { it.isLocal }?.modelId,
            connections = connections,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ModelProvidersUiState(),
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
        viewModelScope.launch {
            runCatching { localModels.download(id) }
        }
    }

    fun cancelDownloadLocal(id: String) {
        viewModelScope.launch {
            runCatching { localModels.cancelDownload(id) }
        }
    }

    fun deleteLocal(id: String) {
        viewModelScope.launch {
            val file = localModels.fileForId(id)
            localEngine.releaseIfUsing(file)
            localModels.delete(id)
            val current = repository.selection.value
            if (current != null && current.isLocal && current.modelId == id) {
                repository.selectModel(null)
            }
        }
    }

    fun importLocal(uri: Uri) {
        if (localImport.value == LocalImportState.Running) return
        localImport.value = LocalImportState.Running
        viewModelScope.launch {
            try {
                localEngine.importFromUri(uri)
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

    fun importLocal(document: PickedDocumentHandle) {
        if (localImport.value == LocalImportState.Running) return
        localImport.value = LocalImportState.Running
        viewModelScope.launch {
            try {
                localEngine.importFromDocument(document)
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
            localModels: LocalModelRepository,
            localEngine: LocalModelEngineManager,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ModelProvidersViewModel(repository, localModels, localEngine) }
        }
    }
}

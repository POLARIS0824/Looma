package com.example.looma.feature.agent.ui.providers

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.domain.ProviderConnection
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@Immutable
internal data class ModelProvidersUiState(
    val loaded: Boolean = false,
    val connections: List<ProviderConnection> = emptyList(),
)

internal class ModelProvidersViewModel(
    repository: AgentProviderRepository,
) : ViewModel() {
    val uiState: StateFlow<ModelProvidersUiState> = combine(
        repository.loaded,
        repository.connections,
    ) { loaded, connections ->
        ModelProvidersUiState(loaded = loaded, connections = connections)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ModelProvidersUiState(),
    )

    companion object {
        fun factory(repository: AgentProviderRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { ModelProvidersViewModel(repository) }
        }
    }
}

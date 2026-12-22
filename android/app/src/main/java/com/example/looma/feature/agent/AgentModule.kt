package com.example.looma.feature.agent

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.AdkAgentRuntime
import com.example.looma.feature.agent.data.provider.AgentModelFactory
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.ui.AgentViewModel
import com.example.looma.feature.agent.ui.providers.ModelProviderEditViewModel
import com.example.looma.feature.agent.ui.providers.ModelProvidersViewModel
import com.example.looma.feature.search.api.NoteSearch
import io.ktor.client.HttpClient

class AgentModule(
    context: Context,
    private val notes: NoteStore,
    private val noteIndex: NoteIndex,
    private val vaults: VaultRepository,
    private val search: NoteSearch,
    httpClient: HttpClient,
) {
    private val catalog = ProviderCatalogClient(httpClient)
    private val models = AgentModelFactory(httpClient)
    private val repository = AgentProviderRepository(
        store = AgentProviderStore(context.applicationContext),
        client = catalog,
    )

    fun agentViewModelFactory(): ViewModelProvider.Factory = AgentViewModel.factory(
        repository = repository,
        runtime = AdkAgentRuntime(notes, noteIndex, vaults, search, models),
        vaults = vaults,
        notes = notes,
    )

    fun modelProvidersViewModelFactory(): ViewModelProvider.Factory =
        ModelProvidersViewModel.factory(repository)

    fun modelProviderEditViewModelFactory(connectionId: String?): ViewModelProvider.Factory =
        ModelProviderEditViewModel.factory(repository, connectionId)
}

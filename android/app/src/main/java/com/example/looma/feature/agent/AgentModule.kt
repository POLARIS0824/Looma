package com.example.looma.feature.agent

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.agent.data.AdkAgentRuntime
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.local.AndroidModelDownloadWork
import com.example.looma.feature.agent.data.local.LocalModelEngineManager
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.data.provider.AgentModelFactory
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.ui.AgentViewModel
import com.example.looma.feature.agent.ui.providers.ModelProviderEditViewModel
import com.example.looma.feature.agent.ui.providers.ModelProvidersViewModel
import com.example.looma.feature.search.api.NoteSearch
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope

class AgentModule(
    context: Context,
    private val notes: NoteStore,
    private val noteIndex: NoteIndex,
    private val vaults: VaultRepository,
    private val search: NoteSearch,
    private val localModels: LocalModelSession,
    httpClient: HttpClient,
    appScope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val catalog = ProviderCatalogClient(httpClient)
    internal val localModelRepository = LocalModelRepository(
        context = appContext,
        scope = appScope,
        workPort = AndroidModelDownloadWork(appContext),
    )
    private val localEngine = LocalModelEngineManager(appContext, localModels, localModelRepository)
    private val models = AgentModelFactory(httpClient, localEngine)
    private val repository = AgentProviderRepository(
        store = AgentProviderStore(appContext),
        client = catalog,
    )

    private val cachedAgentViewModelFactory: ViewModelProvider.Factory by lazy {
        AgentViewModel.factory(
            repository = repository,
            localModels = localModelRepository,
            localEngine = localEngine,
            runtimeFactory = {
                AdkAgentRuntime(
                    context = appContext,
                    notes = notes,
                    noteIndex = noteIndex,
                    vaults = vaults,
                    search = search,
                    models = models,
                    localEngine = localEngine,
                    disabledSkills = { repository.disabledSkills.value },
                )
            },
            vaults = vaults,
            notes = notes,
        )
    }

    private val cachedModelProvidersViewModelFactory: ViewModelProvider.Factory by lazy {
        ModelProvidersViewModel.factory(
            repository = repository,
            localModels = localModelRepository,
            localEngine = localEngine,
        )
    }

    fun agentViewModelFactory(): ViewModelProvider.Factory = cachedAgentViewModelFactory

    fun modelProvidersViewModelFactory(): ViewModelProvider.Factory = cachedModelProvidersViewModelFactory

    fun modelProviderEditViewModelFactory(connectionId: String?): ViewModelProvider.Factory =
        ModelProviderEditViewModel.factory(repository, connectionId)
}

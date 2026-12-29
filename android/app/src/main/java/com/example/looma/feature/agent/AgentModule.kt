package com.example.looma.feature.agent

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import com.example.looma.AgentFeatureContainer
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.note.NoteStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.agent.data.AdkAgentRuntime
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.createBundledSkillSource
import com.example.looma.feature.agent.data.local.AndroidModelDownloadWork
import com.example.looma.feature.agent.data.local.LocalModelEngineManager
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.data.provider.AgentModelFactory
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.ui.AgentViewModel
import com.example.looma.feature.agent.ui.providers.ModelProviderEditViewModel
import com.example.looma.feature.agent.ui.providers.ModelProvidersViewModel
import com.example.looma.feature.search.api.NoteSearch
import com.google.adk.kt.memory.appsearch.AppSearchMemoryService
import com.google.adk.kt.sessions.room.RoomSessionService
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
    providerRepository: AgentProviderRepository? = null,
    sharedLocalModels: LocalModelRepository? = null,
) : AgentFeatureContainer {
    private val appContext = context.applicationContext
    private val appPaths = AppPaths(appContext)
    private val builtInSkills by lazy { createBundledSkillSource(appPaths) }
    internal val localModelRepository = sharedLocalModels ?: LocalModelRepository(
        context = appContext,
        scope = appScope,
        workPort = AndroidModelDownloadWork(appContext),
    )
    private val localEngine = LocalModelEngineManager(appContext, localModels, localModelRepository)
    private val models = AgentModelFactory(httpClient, localEngine)
    private val repository = providerRepository ?: AgentProviderRepository(
        store = AgentProviderStore(appContext),
        client = ProviderCatalogClient(httpClient),
    )

    private val cachedAgentViewModelFactory: ViewModelProvider.Factory by lazy {
        AgentViewModel.factory(
            repository = repository,
            localModels = localModelRepository,
            localEngine = localEngine,
            runtimeFactory = {
                AdkAgentRuntime(
                    notes = notes,
                    noteIndex = noteIndex,
                    vaults = vaults,
                    search = search,
                    models = models,
                    localRuntime = localEngine,
                    builtInSkills = builtInSkills,
                    disabledSkills = { repository.disabledSkills.value },
                    sessionServiceFactory = { RoomSessionService.fromContext(appContext) },
                    memoryServiceFactory = { AppSearchMemoryService.fromContext(appContext) },
                    onWarning = { message, error -> Log.w("AdkAgentRuntime", message, error) },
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

    override fun agentViewModelFactory(): ViewModelProvider.Factory = cachedAgentViewModelFactory

    override fun modelProvidersViewModelFactory(): ViewModelProvider.Factory = cachedModelProvidersViewModelFactory

    override fun modelProviderEditViewModelFactory(connectionId: String?): ViewModelProvider.Factory =
        ModelProviderEditViewModel.factory(repository, connectionId)
}

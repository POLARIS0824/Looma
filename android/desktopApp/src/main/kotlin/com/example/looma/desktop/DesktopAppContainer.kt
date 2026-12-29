package com.example.looma.desktop

import androidx.lifecycle.ViewModelProvider
import com.example.looma.AgentFeatureContainer
import com.example.looma.LoomaAppContainer
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.ui.AgentViewModel
import com.example.looma.feature.agent.ui.providers.ModelProviderEditViewModel
import com.example.looma.feature.agent.ui.providers.ModelProvidersViewModel
import com.example.looma.feature.home.HomeModule
import com.example.looma.feature.imagebed.ImageBedModule
import com.example.looma.feature.note.NoteModule
import com.example.looma.feature.search.SearchModule
import com.example.looma.feature.settings.SettingsModule
import com.example.looma.feature.sync.SyncModule

class DesktopAppContainer(
    private val desktopApp: DesktopAppGraph,
) : LoomaAppContainer {
    private val graph get() = desktopApp.graph
    private val bindings get() = desktopApp.bindings

    override val vaults: VaultRepository
        get() = desktopApp.vaultProvider.repository

    override val vaultStorage: VaultStorageAccess
        get() = bindings.vaultStorage

    override val noteIndex: NoteIndex
        get() = graph.noteIndex

    override val home: HomeModule by lazy {
        HomeModule(
            notes = graph.notes,
            index = graph.noteIndex,
            storage = vaultStorage,
        )
    }

    override val note: NoteModule by lazy {
        NoteModule(
            appPaths = bindings.appPaths,
            notes = graph.notes,
            index = graph.noteIndex,
            images = checkNotNull(graph.imageInserter),
        )
    }

    override val settings: SettingsModule by lazy {
        SettingsModule(
            preferences = checkNotNull(graph.appearancePreferences),
            vaults = vaults,
            storage = vaultStorage,
        )
    }

    override val search: SearchModule by lazy {
        SearchModule(
            vaults = vaults,
            noteIndex = graph.noteIndex,
            keywordSearcher = graph.keywordSearcher,
            semantic = checkNotNull(graph.semanticSearch),
            noteSearch = graph.noteSearch,
            history = checkNotNull(graph.searchHistoryRepository),
            weaveFeedback = checkNotNull(graph.weaveFeedbackStore),
            evictSharedCaches = graph::evictSearchCaches,
            localAiCapabilities = graph.localAiCapabilities,
            localHttpAiSettings = graph.localHttpAiSettings,
        )
    }

    override val imageBed: ImageBedModule by lazy {
        ImageBedModule(
            preferences = checkNotNull(graph.imageBedPreferences),
            uploader = graph.s3ImageBedUploader,
            inserter = checkNotNull(graph.imageInserter),
        )
    }

    override val sync: SyncModule by lazy {
        SyncModule(
            repository = checkNotNull(graph.syncRepository),
        )
    }

    override val agent: AgentFeatureContainer by lazy {
        DesktopAgentContainer(desktopApp, vaults)
    }
}

private class DesktopAgentContainer(
    private val desktopApp: DesktopAppGraph,
    private val vaults: VaultRepository,
) : AgentFeatureContainer {
    private val graph get() = desktopApp.graph
    private val bindings get() = desktopApp.bindings
    private val providerRepository get() = checkNotNull(graph.agentProviderRepository)

    private val cachedAgentViewModelFactory: ViewModelProvider.Factory by lazy {
        AgentViewModel.factory(
            repository = providerRepository,
            localModels = graph.localModelRepository,
            localEngine = bindings.localInferenceRuntime,
            runtimeFactory = {
                bindings.createAgentRuntime(
                    notes = graph.notes,
                    noteIndex = graph.noteIndex,
                    search = graph.noteSearch,
                    httpClient = graph.httpClient,
                    agentProviders = providerRepository,
                )
            },
            vaults = vaults,
            notes = graph.notes,
            localHttpAiSettings = graph.localHttpAiSettings?.settings,
        )
    }

    private val cachedModelProvidersViewModelFactory: ViewModelProvider.Factory by lazy {
        ModelProvidersViewModel.factory(
            repository = providerRepository,
            localModels = graph.localModelRepository,
            localEngine = null,
            localAiCapabilities = graph.localAiCapabilities,
            localHttpAiSettings = graph.localHttpAiSettings,
        )
    }

    override fun agentViewModelFactory(): ViewModelProvider.Factory = cachedAgentViewModelFactory

    override fun modelProvidersViewModelFactory(): ViewModelProvider.Factory = cachedModelProvidersViewModelFactory

    override fun modelProviderEditViewModelFactory(connectionId: String?): ViewModelProvider.Factory =
        ModelProviderEditViewModel.factory(providerRepository, connectionId)
}

package com.example.looma

import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.LocalHttpAiSettingsPort
import com.example.looma.core.media.ImageCompressor
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.checkpointAndCloseBestEffort
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.AgentRuntime
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.imagebed.data.DefaultImageInserter
import com.example.looma.feature.imagebed.data.ImageBedPreferences
import com.example.looma.feature.imagebed.data.S3ImageBedUploader
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.data.KeywordFtsStore
import com.example.looma.feature.search.data.KeywordSearcher
import com.example.looma.feature.search.data.NoteSearchGateway
import com.example.looma.feature.search.data.SearchDatabase
import com.example.looma.feature.search.data.SearchHistoryRepository
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.weave.WeaveFeedbackStore
import com.example.looma.feature.settings.data.AppearancePreferences
import com.example.looma.feature.sync.data.SyncRepository
import io.ktor.client.HttpClient
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

data class LocalAiCapabilities(
    val bundledModelDownloads: Boolean = true,
    val httpInferenceEndpoint: Boolean = false,
    val httpEmbeddingEndpoint: Boolean = false,
)

interface LoomaPlatformBindings {
    val appScope: CoroutineScope
    val vaults: VaultProvider
    val appPaths: AppPaths?
        get() = null
    val localAiCapabilities: LocalAiCapabilities
        get() = LocalAiCapabilities()

    fun createIndexStore(noteFiles: NoteFiles): IndexStorePort

    fun createHttpClient(): HttpClient = createLoomaHttpClient()

    fun createKeywordFtsStore(): KeywordFtsStore? =
        appPaths?.let { paths ->
            KeywordFtsStore(File(paths.noBackupSubdirPath("keyword-search"), "keyword-fts.db"))
        }

    fun createSemanticSearchRepository(
        noteIndex: NoteIndex,
        noteFiles: NoteFiles,
    ): SemanticSearchRepository? = null

    fun createSyncRepository(
        notes: NoteStore,
        s3Client: S3Client,
    ): SyncRepository? = null

    fun createImageBedPreferences(): ImageBedPreferences? =
        appPaths?.let(::ImageBedPreferences)

    fun createAppearancePreferences(): AppearancePreferences? =
        appPaths?.let(::AppearancePreferences)

    fun createSearchDatabase(): SearchDatabase? =
        appPaths?.let(SearchDatabase::build)

    fun createImageCompressor(): ImageCompressor = ImageCompressor()

    fun createAgentProviderStore(): AgentProviderStore? =
        appPaths?.let(::AgentProviderStore)

    fun createLocalModelRepository(): LocalModelRepository? = null

    fun createLocalHttpAiSettingsPort(): LocalHttpAiSettingsPort? = null

    fun createAgentRuntime(
        notes: NoteStore,
        noteIndex: NoteIndex,
        search: NoteSearch,
        httpClient: HttpClient,
        agentProviders: AgentProviderRepository?,
    ): AgentRuntime? = null

    fun close() {}
}

class LoomaGraph(
    private val bindings: LoomaPlatformBindings,
) : AutoCloseable {
    val appScope: CoroutineScope
        get() = bindings.appScope
    val noteFiles: NoteFiles by lazy { NoteFiles() }
    val indexStore: IndexStorePort by lazy { bindings.createIndexStore(noteFiles) }
    val notes: NoteStore by lazy { NoteStore(bindings.vaults, indexStore) }
    val noteIndex: NoteIndex by lazy { NoteIndex(indexStore, noteFiles, bindings.vaults, notes, appScope) }

    private val httpClientLazy = lazy { bindings.createHttpClient() }
    val httpClient: HttpClient by httpClientLazy
    val s3Client: S3Client by lazy { S3Client(httpClient) }

    private val keywordFtsStoreLazy = lazy { bindings.createKeywordFtsStore() }
    val keywordFtsStore: KeywordFtsStore? by keywordFtsStoreLazy

    private val keywordSearcherLazy = lazy {
        val searcher = KeywordSearcher(bindings.vaults, noteFiles, keywordFtsStore)
        if (keywordFtsStore != null) {
            appScope.launch(Dispatchers.IO) {
                noteIndex.changes.collect { change ->
                    if (change is IndexChange.Updated) {
                        searcher.applyIndexChange(change)
                    }
                }
            }
        }
        searcher
    }
    val keywordSearcher: KeywordSearcher by keywordSearcherLazy

    private val semanticSearchLazy = lazy { bindings.createSemanticSearchRepository(noteIndex, noteFiles) }
    val semanticSearch: SemanticSearchRepository? by semanticSearchLazy

    val noteSearch: NoteSearch by lazy {
        NoteSearchGateway(
            vaults = bindings.vaults,
            noteIndex = noteIndex,
            keywordSearcher = keywordSearcher,
            semanticSearch = semanticSearch,
        )
    }

    val appearancePreferences: AppearancePreferences? by lazy { bindings.createAppearancePreferences() }

    private val searchDatabaseLazy = lazy { bindings.createSearchDatabase() }
    val searchDatabase: SearchDatabase? by searchDatabaseLazy
    val searchHistoryRepository: SearchHistoryRepository? by lazy {
        searchDatabase?.let { SearchHistoryRepository(bindings.vaults, it.history()) }
    }
    val weaveFeedbackStore: WeaveFeedbackStore? by lazy {
        searchDatabase?.let { WeaveFeedbackStore(it.weaveFeedback()) }
    }

    val imageBedPreferences: ImageBedPreferences? by lazy { bindings.createImageBedPreferences() }
    val s3ImageBedUploader: S3ImageBedUploader by lazy {
        S3ImageBedUploader(
            s3Client = s3Client,
            compressor = bindings.createImageCompressor(),
        )
    }
    val imageInserter: ImageInserter? by lazy {
        imageBedPreferences?.let { prefs ->
            DefaultImageInserter(
                notes = notes,
                preferences = prefs,
                s3Uploader = s3ImageBedUploader,
            )
        }
    }

    val syncRepository: SyncRepository? by lazy { bindings.createSyncRepository(notes, s3Client) }

    val providerCatalogClient: ProviderCatalogClient by lazy { ProviderCatalogClient(httpClient) }
    val agentProviderRepository: AgentProviderRepository? by lazy {
        bindings.createAgentProviderStore()?.let { store ->
            AgentProviderRepository(
                store = store,
                client = providerCatalogClient,
                scope = appScope,
            )
        }
    }
    val localAiCapabilities: LocalAiCapabilities
        get() = bindings.localAiCapabilities
    val localModelRepository: LocalModelRepository? by lazy {
        if (bindings.localAiCapabilities.bundledModelDownloads) {
            bindings.createLocalModelRepository()
        } else {
            null
        }
    }
    val localHttpAiSettings: LocalHttpAiSettingsPort? by lazy {
        if (bindings.localAiCapabilities.httpInferenceEndpoint || bindings.localAiCapabilities.httpEmbeddingEndpoint) {
            bindings.createLocalHttpAiSettingsPort()
        } else {
            null
        }
    }

    private val agentRuntimeLazy = lazy {
        bindings.createAgentRuntime(
            notes = notes,
            noteIndex = noteIndex,
            search = noteSearch,
            httpClient = httpClient,
            agentProviders = agentProviderRepository,
        )
    }
    val agentRuntime: AgentRuntime? by agentRuntimeLazy

    fun evictSearchCaches() {
        if (semanticSearchLazy.isInitialized()) semanticSearchLazy.value?.evictCache()
        if (keywordFtsStoreLazy.isInitialized()) keywordFtsStoreLazy.value?.evictCache()
        if (keywordSearcherLazy.isInitialized()) keywordSearcherLazy.value.clearReconciliationState()
    }

    override fun close() {
        if (agentRuntimeLazy.isInitialized()) {
            runCatching { agentRuntimeLazy.value?.close() }
        }
        if (semanticSearchLazy.isInitialized()) {
            runCatching { semanticSearchLazy.value?.close() }
        }
        if (keywordFtsStoreLazy.isInitialized()) {
            runCatching { keywordFtsStoreLazy.value?.close() }
        }
        if (searchDatabaseLazy.isInitialized()) {
            searchDatabaseLazy.value?.checkpointAndCloseBestEffort()
        }
        if (httpClientLazy.isInitialized()) {
            runCatching { httpClientLazy.value.close() }
        }
        runCatching { bindings.close() }
    }

    companion object {
        fun create(bindings: LoomaPlatformBindings): LoomaGraph = LoomaGraph(bindings)
    }
}

package com.example.looma

import android.app.Application
import com.example.looma.data.assistant.AnswerModels
import com.example.looma.data.assistant.LocalGenerator
import com.example.looma.data.assistant.LoomaModelSettingsRepository
import com.example.looma.data.assistant.ModelSettingsRepository
import com.example.looma.data.assistant.VaultEvidence
import com.example.looma.data.assistant.WeaveFeedbackStore
import com.example.looma.data.assistant.history.AskHistoryRepository
import com.example.looma.data.assistant.history.RoomAskHistoryRepository
import com.example.looma.data.assistant.runtime.AgentRuntimeExecutor
import com.example.looma.data.assistant.runtime.DefaultAgentRuntimeExecutor
import com.example.looma.data.assistant.sessions.DefaultLlmSessionManager
import com.example.looma.data.assistant.sessions.LlmSessionManager
import com.example.looma.data.assistant.skills.VaultSkillManager
import com.example.looma.data.assistant.tools.CreateNoteTool
import com.example.looma.data.assistant.tools.DefaultToolsProvider
import com.example.looma.data.assistant.tools.KeywordSearchTool
import com.example.looma.data.assistant.tools.ListNotesTool
import com.example.looma.data.assistant.tools.LoadSkillTool
import com.example.looma.data.assistant.tools.NoteLinksTool
import com.example.looma.data.assistant.tools.ReadNoteTool
import com.example.looma.data.assistant.tools.SemanticSearchTool
import com.example.looma.data.assistant.tools.SkillCatalog
import com.example.looma.data.assistant.tools.ToolsProvider
import com.example.looma.data.assistant.api.ApiConnectionStore
import com.example.looma.data.assistant.api.ApiModelProvider
import com.example.looma.data.assistant.api.KtorApiClient
import com.example.looma.data.assistant.firebase.FirebaseBootstrap
import com.example.looma.data.assistant.firebase.FirebaseHybridModelProvider
import com.example.looma.data.assistant.hybrid.HybridAskOrchestrator
import com.example.looma.data.assistant.hybrid.VaultPassageRetriever
import com.example.looma.feature.ask.HybridAsk
import android.app.ActivityManager
import android.net.ConnectivityManager
import com.example.looma.data.assistant.local.LocalModelRepository
import kotlinx.coroutines.flow.map
import android.net.NetworkCapabilities
import com.example.looma.data.folder.FolderRepository
import com.example.looma.data.image.ImageUploader
import com.example.looma.data.index.NoteIndexDatabase
import com.example.looma.data.index.RoomNoteIndex
import com.example.looma.data.inference.LocalModelSession
import com.example.looma.data.note.NoteRepository
import com.example.looma.data.s3.createLoomaHttpClient
import com.example.looma.data.search.SearchHistoryRepository
import com.example.looma.data.search.SemanticSearchRepository
import com.example.looma.data.settings.SettingsRepository
import com.example.looma.data.sync.SyncRepository
import com.example.looma.data.vault.VaultRepository
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.size.Precision

class LoomaApp : Application(), SingletonImageLoader.Factory {
    private var firebaseConfigured = false

    override fun onCreate() {
        super.onCreate()
        firebaseConfigured = FirebaseBootstrap.initialize(this)
    }

    val vaultRepository by lazy { VaultRepository(this) }
    private val indexDatabase by lazy { NoteIndexDatabase.get(this) }
    internal val httpClient by lazy { createLoomaHttpClient() }
    val noteRepository: NoteRepository by lazy {
        NoteRepository(
            vaultRepository,
            RoomNoteIndex(indexDatabase) { delta ->
                try {
                    semanticSearchRepository.recordChanges(delta)
                } catch (error: Exception) {
                    android.util.Log.w("SemanticIndex", "Could not record derived index changes", error)
                }
            },
            onFilesChanged = { vault, delta -> updateSemanticIndex { semanticSearchRepository.filesChanged(vault, delta) } },
            onVaultScanned = { vault, partial ->
                updateSemanticIndex { semanticSearchRepository.resumeUpdates(vault, partial) }
            },
        )
    }
    val searchHistoryRepository by lazy {
        SearchHistoryRepository(vaultRepository, indexDatabase.searchHistoryDao())
    }
    val settingsRepository by lazy { SettingsRepository(this) }
    private val modelSession = LocalModelSession(lowMemory = ::isLowMemoryDevice)
    internal val localModelRepository by lazy { LocalModelRepository(this) }
    val semanticSearchRepository by lazy {
        SemanticSearchRepository(this, noteRepository, vaultRepository, settingsRepository, modelSession)
    }
    private val weaveFeedbackStore by lazy { WeaveFeedbackStore(this) }
    internal val evidence by lazy { VaultEvidence(vaultRepository, noteRepository, semanticSearchRepository, weaveFeedbackStore) }
    private val localGenerator by lazy { LocalGenerator(this, modelSession, localModelRepository) }
    private val apiConnectionStore by lazy { ApiConnectionStore(this) }
    private val ktorApiClient by lazy { KtorApiClient(httpClient) }
    internal val modelSettingsRepository: ModelSettingsRepository by lazy {
        LoomaModelSettingsRepository(
            store = apiConnectionStore,
            apiClient = ktorApiClient,
            local = localModelRepository,
            generator = localGenerator,
            defaultModel = settingsRepository.settings.map { it.askModelId },
            saveDefaultModel = settingsRepository::setAskModelId,
            firebaseConfigured = firebaseConfigured,
        )
    }
    private val apiModelProvider by lazy { ApiModelProvider(modelSettingsRepository.connections, ktorApiClient) }
    private val firebaseHybridModelProvider by lazy { FirebaseHybridModelProvider(firebaseConfigured) }
    internal val answerModels by lazy {
        AnswerModels(
            listOf(firebaseHybridModelProvider, localGenerator, apiModelProvider),
        )
    }
    internal val llmSessionManager: LlmSessionManager by lazy { DefaultLlmSessionManager() }
    internal val agentRuntimeExecutor: AgentRuntimeExecutor by lazy {
        DefaultAgentRuntimeExecutor(sessionManager = llmSessionManager)
    }
    internal val hybridAsk: HybridAsk by lazy {
        val orchestrator = HybridAskOrchestrator(
            executor = agentRuntimeExecutor,
            provider = firebaseHybridModelProvider,
            retriever = VaultPassageRetriever(semanticSearchRepository, vaultRepository, noteRepository),
            isOnline = ::isOnline,
        )
        HybridAsk(orchestrator::stream)
    }
    internal val askHistoryRepository: AskHistoryRepository by lazy {
        RoomAskHistoryRepository(indexDatabase.askHistoryDao())
    }
    internal val skillCatalog: SkillCatalog by lazy {
        VaultSkillManager(vaultRepository)
    }
    internal val askToolsProvider: ToolsProvider by lazy {
        DefaultToolsProvider(
            listOf(
                SemanticSearchTool(semanticSearchRepository, vaultRepository, noteRepository),
                ReadNoteTool(vaultRepository, noteRepository),
                ListNotesTool(vaultRepository, noteRepository),
                KeywordSearchTool(vaultRepository, noteRepository),
                NoteLinksTool(vaultRepository, noteRepository),
                CreateNoteTool(vaultRepository, noteRepository),
                LoadSkillTool(skillCatalog),
            ),
        )
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) modelSession.releaseIdle()
    }

    private fun isLowMemoryDevice(): Boolean {
        val manager = getSystemService(ActivityManager::class.java) ?: return false
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return manager.isLowRamDevice || info.totalMem < LOW_MEMORY_BYTES
    }

    private fun isOnline(): Boolean {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return true
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    val folderRepository by lazy { FolderRepository(noteRepository) }
    val imageUploader by lazy { ImageUploader(this, vaultRepository, httpClient) }
    val syncRepository by lazy {
        SyncRepository(
            this,
            vaultRepository,
            settingsRepository,
            noteRepository,
            indexDatabase.syncStateDao(),
            httpClient,
        )
    }

    private suspend fun updateSemanticIndex(action: suspend () -> Unit) {
        try {
            action()
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            android.util.Log.w("SemanticIndex", "Could not schedule derived index maintenance", error)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .precision(Precision.INEXACT)
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .build()
            }
            .build()

    private companion object {
        const val LOW_MEMORY_BYTES = 6_000_000_000L
    }
}

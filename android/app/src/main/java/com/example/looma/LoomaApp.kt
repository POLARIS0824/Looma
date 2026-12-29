package com.example.looma

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.AndroidSystemMemoryMonitor
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.ui.image.createImageLoader
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.AgentModule
import com.example.looma.feature.agent.data.local.AndroidModelDownloadWork
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.home.HomeModule
import com.example.looma.feature.imagebed.ImageBedModule
import com.example.looma.feature.note.NoteModule
import com.example.looma.feature.search.SearchModule
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.semantic.SemanticSearchWork
import com.example.looma.feature.settings.SettingsModule
import com.example.looma.feature.sync.SyncModule
import com.example.looma.feature.sync.data.SyncDatabase
import com.example.looma.feature.sync.data.SyncPreferences
import com.example.looma.feature.sync.data.SyncRepository
import com.example.looma.feature.sync.data.SyncWork
import io.ktor.client.HttpClient
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LoomaApp : Application(), SingletonImageLoader.Factory, LoomaAppContainer {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val appPaths by lazy { AppPaths(this) }
    override val vaultStorage by lazy { VaultStorageAccess(this) }
    override val vaults by lazy { VaultRepository(appPaths, vaultStorage, appScope) }

    val memoryMonitor by lazy { AndroidSystemMemoryMonitor(this) }
    val localModels by lazy {
        LocalModelSession(lowMemory = memoryMonitor::isLowMemoryDevice).also { session ->
            memoryMonitor.registerPressureListener(session::releaseIdle)
        }
    }

    val graph by lazy {
        LoomaGraph.create(
            object : LoomaPlatformBindings {
                override val appScope: CoroutineScope get() = this@LoomaApp.appScope
                override val vaults: VaultProvider get() = this@LoomaApp.vaults
                override val appPaths: AppPaths get() = this@LoomaApp.appPaths

                override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort =
                    IndexStore(IndexDatabase.build(this@LoomaApp.appPaths), noteFiles)

                override fun createSemanticSearchRepository(
                    noteIndex: NoteIndex,
                    noteFiles: NoteFiles,
                ): SemanticSearchRepository = SemanticSearchRepository(
                    context = this@LoomaApp,
                    vaults = this@LoomaApp.vaults,
                    noteIndex = noteIndex,
                    files = noteFiles,
                    session = localModels,
                    scope = this@LoomaApp.appScope,
                    workFactory = { modelFiles, store ->
                        SemanticSearchWork(this@LoomaApp, this@LoomaApp.vaults, modelFiles, store)
                    },
                )

                override fun createSyncRepository(
                    notes: NoteStore,
                    s3Client: S3Client,
                ): SyncRepository = SyncRepository(
                    work = SyncWork(this@LoomaApp),
                    vaults = this@LoomaApp.vaults,
                    preferences = SyncPreferences(this@LoomaApp.appPaths),
                    notes = notes,
                    syncStateDao = SyncDatabase.build(this@LoomaApp.appPaths).syncStateDao(),
                    s3Client = s3Client,
                )

                override fun createLocalModelRepository(): LocalModelRepository = LocalModelRepository(
                    context = this@LoomaApp,
                    scope = this@LoomaApp.appScope,
                    workPort = AndroidModelDownloadWork(this@LoomaApp),
                )
            },
        )
    }

    val notes: NoteStore get() = graph.notes
    override val noteIndex: NoteIndex get() = graph.noteIndex

    val httpClient: HttpClient get() = graph.httpClient
    val s3Client: S3Client get() = graph.s3Client
    override val imageBed by lazy {
        ImageBedModule(
            preferences = checkNotNull(graph.imageBedPreferences),
            uploader = graph.s3ImageBedUploader,
            inserter = checkNotNull(graph.imageInserter),
        )
    }
    override val sync by lazy {
        SyncModule(repository = checkNotNull(graph.syncRepository))
    }

    override val home by lazy { HomeModule(notes, noteIndex, vaultStorage) }
    override val note by lazy { NoteModule(appPaths, notes, noteIndex, imageBed.inserter) }
    override val settings by lazy {
        SettingsModule(
            preferences = checkNotNull(graph.appearancePreferences),
            vaults = vaults,
            storage = vaultStorage,
        )
    }

    private val searchLazy = lazy {
        SearchModule(
            vaults = vaults,
            noteIndex = noteIndex,
            keywordSearcher = graph.keywordSearcher,
            semantic = checkNotNull(graph.semanticSearch),
            noteSearch = graph.noteSearch,
            history = checkNotNull(graph.searchHistoryRepository),
            weaveFeedback = checkNotNull(graph.weaveFeedbackStore),
            evictSharedCaches = graph::evictSearchCaches,
        )
    }
    override val search: SearchModule by searchLazy
    override val agent by lazy {
        AgentModule(
            context = this,
            notes = notes,
            noteIndex = noteIndex,
            vaults = vaults,
            search = search.noteSearch,
            localModels = localModels,
            httpClient = httpClient,
            appScope = appScope,
            providerRepository = graph.agentProviderRepository,
            sharedLocalModels = graph.localModelRepository,
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        memoryMonitor.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            if (searchLazy.isInitialized()) search.evictVectorCache()
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        createImageLoader(context, File(appPaths.cacheSubdirPath("image_cache")))
}

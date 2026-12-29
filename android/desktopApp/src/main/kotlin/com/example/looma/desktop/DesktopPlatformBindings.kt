package com.example.looma.desktop

import com.example.looma.LocalAiCapabilities
import com.example.looma.LoomaGraph
import com.example.looma.LoomaPlatformBindings
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.core.localmodel.DesktopEmbeddingRuntime
import com.example.looma.core.localmodel.DesktopSystemMemoryMonitor
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalHttpAiSettingsPort
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.DesktopVaultWatcher
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.core.vault.VaultWatcher
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.feature.agent.data.AdkAgentRuntime
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentRuntime
import com.example.looma.feature.agent.data.createBundledSkillSource
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceConfig
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceRuntime
import com.example.looma.feature.agent.data.local.LocalInferenceRuntime
import com.example.looma.feature.agent.data.memory.SqliteMemoryService
import com.example.looma.feature.agent.data.provider.AgentModelFactory
import com.example.looma.feature.agent.data.session.AgentSessionDatabase
import com.example.looma.feature.agent.data.session.KmpRoomSessionService
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.data.semantic.DesktopSemanticWorkPort
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.semantic.VectorSpaceKey
import com.example.looma.feature.sync.data.DesktopSyncWorkPort
import com.example.looma.feature.sync.data.SyncDatabase
import com.example.looma.feature.sync.data.SyncPreferences
import com.example.looma.feature.sync.data.SyncRepository
import com.google.adk.kt.memory.MemoryService
import com.google.adk.kt.sessions.SessionService
import com.google.adk.kt.skills.SkillSource
import io.ktor.client.HttpClient
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

class DesktopPlatformBindings(
    override val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    override val appPaths: AppPaths = AppPaths(),
    val vaultStorage: VaultStorageAccess = VaultStorageAccess(),
    val vaultProvider: DesktopVaultProvider = DesktopVaultProvider(
        appPaths = appPaths,
        storage = vaultStorage,
        scope = appScope,
    ),
    val workRunner: DesktopWorkRunner = DesktopWorkRunner(parentScope = appScope),
    val vaultWatcher: VaultWatcher = DesktopVaultWatcher(scope = appScope),
    val localAiPreferences: DesktopLocalAiPreferences = DesktopLocalAiPreferences(
        appPaths = appPaths,
        scope = appScope,
    ),
    val httpClient: HttpClient = createLoomaHttpClient(),
    val localInferenceConfig: () -> DesktopLocalInferenceConfig? = {
        localAiPreferences.currentSettings().toLocalInferenceConfig()
    },
    val localEmbeddingConfig: () -> DesktopEmbeddingConfig? = {
        localAiPreferences.currentSettings().toEmbeddingConfig()
    },
    val localInferenceDelegate: LocalInferenceRuntime? = null,
    val localEmbeddingDelegate: EmbeddingRuntime? = null,
    val systemMemoryMonitor: SystemMemoryMonitor = DesktopSystemMemoryMonitor(),
) : LoomaPlatformBindings {
    override val vaults: VaultProvider
        get() = vaultProvider

    override val localAiCapabilities: LocalAiCapabilities = LocalAiCapabilities(
        bundledModelDownloads = false,
        httpInferenceEndpoint = true,
        httpEmbeddingEndpoint = true,
    )

    val localModelSession: LocalModelSession = LocalModelSession(systemMemoryMonitor)

    val builtInSkills: SkillSource by lazy { createBundledSkillSource(appPaths) }

    val embeddingRuntime: EmbeddingRuntime = DesktopEmbeddingRuntime(
        session = localModelSession,
        httpClient = httpClient,
        configProvider = localEmbeddingConfig,
        delegate = localEmbeddingDelegate,
    )

    val localInferenceRuntime: LocalInferenceRuntime = DesktopLocalInferenceRuntime(
        session = localModelSession,
        httpClient = httpClient,
        configProvider = localInferenceConfig,
        delegate = localInferenceDelegate,
    )

    private val indexDatabaseLazy = lazy {
        IndexDatabase.build(appPaths).also { db ->
            appScope.coroutineContext[Job]?.invokeOnCompletion {
                runCatching { db.close() }
            }
        }
    }

    private val syncDatabaseLazy = lazy {
        SyncDatabase.build(appPaths).also { db ->
            appScope.coroutineContext[Job]?.invokeOnCompletion {
                runCatching { db.close() }
            }
        }
    }

    private val agentSessionDatabaseLazy = lazy {
        AgentSessionDatabase.build(appPaths).also { db ->
            appScope.coroutineContext[Job]?.invokeOnCompletion {
                runCatching { db.close() }
            }
        }
    }

    private val sqliteMemoryServiceLazy = lazy {
        SqliteMemoryService(
            databasePath = appPaths.databasePath(SqliteMemoryService.DATABASE_NAME),
            embeddingRuntime = embeddingRuntime,
        )
    }

    override fun createHttpClient(): HttpClient = httpClient

    override fun createLocalHttpAiSettingsPort(): LocalHttpAiSettingsPort =
        DesktopLocalHttpAiSettingsPort(
            preferences = localAiPreferences,
            httpClient = httpClient,
            scope = appScope,
        )

    override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort =
        IndexStore(indexDatabaseLazy.value, noteFiles)

    override fun createSemanticSearchRepository(
        noteIndex: NoteIndex,
        noteFiles: NoteFiles,
    ): SemanticSearchRepository {
        lateinit var repository: SemanticSearchRepository
        repository = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = vaultProvider,
            noteIndex = noteIndex,
            files = noteFiles,
            session = localModelSession,
            scope = appScope,
            workFactory = { _, _ ->
                DesktopSemanticWorkPort(
                    runner = workRunner,
                    currentVault = vaultProvider.currentVault,
                    requireCurrentVault = { vaultProvider.requireCurrentVault() },
                    storeProvider = { repository.store },
                    modelIsReady = { embeddingRuntime.isReady },
                    downloadModel = null,
                    rebuildIndex = { target, incremental, onProgress ->
                        repository.rebuildIndex(target, incremental, onProgress)
                    },
                    supported = true,
                )
            },
            embedderFactory = { embeddingRuntime },
            modelAvailable = { embeddingRuntime.isReady },
            vectorSpaceId = {
                val config = localEmbeddingConfig()
                if (config == null) {
                    VectorSpaceKey("unconfigured", EmbeddingRuntime.DIMENSIONS).fileKey()
                } else {
                    VectorSpaceKey(config.modelId, config.dimensions).fileKey()
                }
            },
            recoverFromDimensionMismatch = true,
        )
        localAiPreferences.addOnEmbeddingSettingsChangedListener {
            repository.notifyModelChanged()
        }
        return repository
    }

    override fun createSyncRepository(
        notes: NoteStore,
        s3Client: S3Client,
    ): SyncRepository {
        lateinit var repository: SyncRepository
        val workPort = DesktopSyncWorkPort(
            runner = workRunner,
            runSync = { target, onProgress ->
                repository.runSync(target, onProgress)
            },
        )
        repository = SyncRepository(
            work = workPort,
            vaults = vaultProvider,
            preferences = SyncPreferences(appPaths),
            notes = notes,
            syncStateDao = syncDatabaseLazy.value.syncStateDao(),
            s3Client = s3Client,
        )
        return repository
    }

    override fun createAgentRuntime(
        notes: NoteStore,
        noteIndex: NoteIndex,
        search: NoteSearch,
        httpClient: HttpClient,
        agentProviders: AgentProviderRepository?,
    ): AgentRuntime = AdkAgentRuntime(
        notes = notes,
        noteIndex = noteIndex,
        vaults = vaultProvider,
        search = search,
        models = AgentModelFactory(httpClient, localInferenceRuntime),
        localRuntime = localInferenceRuntime,
        builtInSkills = builtInSkills,
        disabledSkills = { agentProviders?.disabledSkills?.value.orEmpty() },
        sessionServiceFactory = { createAgentSessionService() },
        memoryServiceFactory = { createAgentMemoryService() },
    )

    fun createAgentSessionService(): SessionService =
        KmpRoomSessionService(agentSessionDatabaseLazy.value)

    fun createAgentMemoryService(): MemoryService = sqliteMemoryServiceLazy.value

    override fun close() {
        runCatching { vaultWatcher.close() }
        runCatching { workRunner.close() }
        if (sqliteMemoryServiceLazy.isInitialized()) {
            runCatching { sqliteMemoryServiceLazy.value.close() }
        }
        if (agentSessionDatabaseLazy.isInitialized()) {
            runCatching { agentSessionDatabaseLazy.value.close() }
        }
        if (syncDatabaseLazy.isInitialized()) {
            runCatching { syncDatabaseLazy.value.close() }
        }
        if (indexDatabaseLazy.isInitialized()) {
            runCatching { indexDatabaseLazy.value.close() }
        }
        runCatching { embeddingRuntime.close() }
        runCatching { httpClient.close() }
        runCatching { systemMemoryMonitor.close() }
    }
}

data class DesktopAppGraph(
    val graph: LoomaGraph,
    val vaultProvider: DesktopVaultProvider,
    val bindings: DesktopPlatformBindings,
) : AutoCloseable {
    override fun close() {
        graph.close()
    }
}

fun createDesktopGraph(
    vaultDirectory: File? = null,
    defaultVaultDirectory: File? = null,
    appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    appPaths: AppPaths = AppPaths(),
    httpClient: HttpClient = createLoomaHttpClient(),
): DesktopAppGraph {
    val storage = VaultStorageAccess()
    val provider = DesktopVaultProvider(
        initialDirectory = vaultDirectory,
        defaultDirectory = defaultVaultDirectory,
        appPaths = appPaths,
        storage = storage,
        scope = appScope,
    )
    val bindings = DesktopPlatformBindings(
        appScope = appScope,
        appPaths = appPaths,
        vaultStorage = storage,
        vaultProvider = provider,
        httpClient = httpClient,
    )
    return DesktopAppGraph(
        graph = LoomaGraph.create(bindings),
        vaultProvider = provider,
        bindings = bindings,
    )
}

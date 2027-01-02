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
import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.checkpointAndCloseBestEffort
import com.example.looma.core.vault.DesktopVaultWatcher
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.core.vault.VaultWatcher
import com.example.looma.core.work.BackgroundWorkKind
import com.example.looma.core.work.DefaultDesktopConnectivityMonitor
import com.example.looma.core.work.DesktopConnectivityMonitor
import com.example.looma.core.work.DesktopWorkIntentStore
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.core.work.PersistedWorkIntent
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
import com.example.looma.feature.sync.data.SyncNotConfiguredException
import com.example.looma.feature.sync.data.SyncPreferences
import com.example.looma.feature.sync.data.SyncRepository
import com.example.looma.feature.sync.domain.RemotePrefix
import com.google.adk.kt.memory.MemoryService
import com.google.adk.kt.sessions.SessionService
import com.google.adk.kt.skills.SkillSource
import io.ktor.client.HttpClient
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DesktopPlatformBindings(
    override val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    override val appPaths: AppPaths = AppPaths(),
    val vaultStorage: VaultStorageAccess = VaultStorageAccess(),
    val vaultProvider: DesktopVaultProvider = DesktopVaultProvider(
        appPaths = appPaths,
        storage = vaultStorage,
        scope = appScope,
    ),
    val workIntentStore: DesktopWorkIntentStore = DesktopWorkIntentStore(appPaths),
    val connectivityMonitor: DesktopConnectivityMonitor = DefaultDesktopConnectivityMonitor(),
    val workRunner: DesktopWorkRunner = DesktopWorkRunner(
        parentScope = appScope,
        connectivityMonitor = connectivityMonitor,
        intentStore = workIntentStore,
    ),
    val vaultWatcher: VaultWatcher = DesktopVaultWatcher(scope = appScope),
    val localAiPreferences: DesktopLocalAiPreferences = DesktopLocalAiPreferences(
        appPaths = appPaths,
        scope = appScope,
    ),
    val httpClient: HttpClient = createLoomaHttpClient(),
    val localAiHttpClient: HttpClient = createLoomaHttpClient(
        readTimeoutSeconds = LOCAL_AI_READ_TIMEOUT_SECONDS,
    ),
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
        httpClient = localAiHttpClient,
        configProvider = localEmbeddingConfig,
        delegate = localEmbeddingDelegate,
    )

    val localInferenceRuntime: LocalInferenceRuntime = DesktopLocalInferenceRuntime(
        session = localModelSession,
        httpClient = localAiHttpClient,
        configProvider = localInferenceConfig,
        delegate = localInferenceDelegate,
    )

    private val indexDatabaseLazy = lazy {
        IndexDatabase.build(appPaths).also { db ->
            appScope.coroutineContext[Job]?.invokeOnCompletion {
                db.checkpointAndCloseBestEffort()
            }
        }
    }

    private val syncPreferencesLazy = lazy { SyncPreferences(appPaths) }
    val syncPreferences: SyncPreferences by syncPreferencesLazy

    private val syncDatabaseLazy = lazy {
        SyncDatabase.build(appPaths).also { db ->
            appScope.coroutineContext[Job]?.invokeOnCompletion {
                db.checkpointAndCloseBestEffort()
            }
        }
    }

    private val agentSessionDatabaseLazy = lazy {
        AgentSessionDatabase.build(appPaths).also { db ->
            appScope.coroutineContext[Job]?.invokeOnCompletion {
                db.checkpointAndCloseBestEffort()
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
                    intentStore = workIntentStore,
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
                repository.runSync(
                    target = target,
                    onProgress = onProgress,
                    recordFailureOnException = false,
                )
            },
            intentStore = workIntentStore,
            onTerminalFailure = { target, error ->
                repository.recordSyncFailure(target, error)
            },
        )
        repository = SyncRepository(
            work = workPort,
            vaults = vaultProvider,
            preferences = syncPreferences,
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

    fun restorePendingWork(graph: LoomaGraph): Job = appScope.launch(Dispatchers.IO) {
        val pending = workIntentStore.loadAll()
        if (pending.isEmpty()) return@launch
        val activeVault = vaultProvider.currentVault.first()
        for (intent in pending) {
            restoreIntent(graph, intent, activeVault)
        }
    }

    private suspend fun restoreIntent(
        graph: LoomaGraph,
        intent: PersistedWorkIntent,
        activeVault: com.example.looma.core.model.Vault?,
    ) {
        when (intent.workKind()) {
            BackgroundWorkKind.Sync -> restoreSyncIntent(graph, intent, activeVault)
            BackgroundWorkKind.SemanticIndex -> restoreSemanticIndexIntent(graph, intent, activeVault)
            BackgroundWorkKind.SemanticModelDownload -> {
                if (!localAiCapabilities.bundledModelDownloads) {
                    workIntentStore.remove(intent.key)
                } else {
                    try {
                        graph.semanticSearch?.enqueueModelDownload()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        workIntentStore.remove(intent.key)
                    }
                }
            }
            else -> workIntentStore.remove(intent.key)
        }
    }

    private suspend fun restoreSyncIntent(
        graph: LoomaGraph,
        intent: PersistedWorkIntent,
        activeVault: com.example.looma.core.model.Vault?,
    ) {
        if (!matchesVault(intent, activeVault)) {
            workIntentStore.remove(intent.key)
            return
        }
        val settings = syncPreferences.settings.first()
        if (settings.credentialsUnavailable ||
            !settings.config.isConfigured ||
            RemotePrefix.normalizeOrNull(settings.config.remotePrefix) == null
        ) {
            workIntentStore.remove(intent.key)
            return
        }
        try {
            graph.syncRepository?.enqueueSync() ?: workIntentStore.remove(intent.key)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SyncNotConfiguredException) {
            workIntentStore.remove(intent.key)
        } catch (e: S3Exception) {
            if (e.kind == S3ErrorKind.InvalidConfig) {
                workIntentStore.remove(intent.key)
            }
        } catch (_: IllegalStateException) {
            workIntentStore.remove(intent.key)
        } catch (_: Exception) {
        }
    }

    private suspend fun restoreSemanticIndexIntent(
        graph: LoomaGraph,
        intent: PersistedWorkIntent,
        activeVault: com.example.looma.core.model.Vault?,
    ) {
        if (activeVault == null || !matchesVault(intent, activeVault)) {
            workIntentStore.remove(intent.key)
            return
        }
        localAiPreferences.loadInitial()
        if (!embeddingRuntime.isReady) {
            workIntentStore.remove(intent.key)
            return
        }
        val semantic = graph.semanticSearch
        if (semantic == null || !semantic.store.enabled(activeVault.id)) {
            workIntentStore.remove(intent.key)
            return
        }
        val incremental = intent.payload[DesktopSemanticWorkPort.PAYLOAD_INCREMENTAL] == true.toString()
        try {
            if (incremental) {
                if (semantic.store.hasPending(activeVault.id)) {
                    semantic.enqueuePendingUpdates(activeVault)
                } else {
                    workIntentStore.remove(intent.key)
                }
            } else {
                semantic.enqueueIndex()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            workIntentStore.remove(intent.key)
        }
    }

    private fun matchesVault(
        intent: PersistedWorkIntent,
        vault: com.example.looma.core.model.Vault?,
    ): Boolean {
        if (vault == null) return false
        val expectedId = intent.payload[DesktopSyncWorkPort.PAYLOAD_VAULT_ID] ?: return false
        val expectedRoot = intent.payload[DesktopSyncWorkPort.PAYLOAD_VAULT_ROOT_PATH] ?: return false
        if (vault.id.value != expectedId || vault.rootPath != expectedRoot) return false
        return File(vault.rootPath).isDirectory
    }

    override fun close() {
        runCatching { vaultWatcher.close() }
        runCatching { workRunner.close() }
        if (sqliteMemoryServiceLazy.isInitialized()) {
            runCatching { sqliteMemoryServiceLazy.value.close() }
        }
        if (agentSessionDatabaseLazy.isInitialized()) {
            agentSessionDatabaseLazy.value.checkpointAndCloseBestEffort()
        }
        if (syncDatabaseLazy.isInitialized()) {
            syncDatabaseLazy.value.checkpointAndCloseBestEffort()
        }
        if (indexDatabaseLazy.isInitialized()) {
            indexDatabaseLazy.value.checkpointAndCloseBestEffort()
        }
        runCatching { embeddingRuntime.close() }
        if (localAiHttpClient !== httpClient) {
            runCatching { localAiHttpClient.close() }
        }
        runCatching { httpClient.close() }
        runCatching { systemMemoryMonitor.close() }
    }

    companion object {
        const val LOCAL_AI_READ_TIMEOUT_SECONDS: Long = 300L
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
    localAiHttpClient: HttpClient = createLoomaHttpClient(
        readTimeoutSeconds = DesktopPlatformBindings.LOCAL_AI_READ_TIMEOUT_SECONDS,
    ),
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
        localAiHttpClient = localAiHttpClient,
    )
    val graph = LoomaGraph.create(bindings)
    bindings.restorePendingWork(graph)
    return DesktopAppGraph(
        graph = graph,
        vaultProvider = provider,
        bindings = bindings,
    )
}

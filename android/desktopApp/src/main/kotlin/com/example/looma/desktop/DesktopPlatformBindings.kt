package com.example.looma.desktop

import com.example.looma.LoomaGraph
import com.example.looma.LoomaPlatformBindings
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.core.localmodel.DesktopEmbeddingRuntime
import com.example.looma.core.localmodel.DesktopSystemMemoryMonitor
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.feature.agent.data.createBundledSkillSource
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceConfig
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceRuntime
import com.example.looma.feature.agent.data.local.GenerationModelCatalog
import com.example.looma.feature.agent.data.local.LocalInferenceRuntime
import com.example.looma.feature.agent.data.memory.SqliteMemoryService
import com.example.looma.feature.agent.data.session.AgentSessionDatabase
import com.example.looma.feature.agent.data.session.KmpRoomSessionService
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
    val appPaths: AppPaths = AppPaths(),
    val vaultStorage: VaultStorageAccess = VaultStorageAccess(),
    val vaultProvider: DesktopVaultProvider = DesktopVaultProvider(
        appPaths = appPaths,
        storage = vaultStorage,
        scope = appScope,
    ),
    val workRunner: DesktopWorkRunner = DesktopWorkRunner(parentScope = appScope),
    val httpClient: HttpClient? = null,
    val localInferenceConfig: () -> DesktopLocalInferenceConfig? = { null },
    val localEmbeddingConfig: () -> DesktopEmbeddingConfig? = { null },
    val localInferenceDelegate: LocalInferenceRuntime? = null,
    val localEmbeddingDelegate: EmbeddingRuntime? = null,
) : LoomaPlatformBindings {
    override val vaults: VaultProvider
        get() = vaultProvider

    val systemMemoryMonitor: SystemMemoryMonitor = DesktopSystemMemoryMonitor()

    val localModelSession: LocalModelSession = LocalModelSession(systemMemoryMonitor)

    val generationModelCatalog: GenerationModelCatalog = GenerationModelCatalog(systemMemoryMonitor)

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
                db.close()
            }
        }
    }

    override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort =
        IndexStore(indexDatabaseLazy.value, noteFiles)

    fun createAgentSessionService(): SessionService =
        KmpRoomSessionService(AgentSessionDatabase.build(appPaths))

    fun createAgentMemoryService(): MemoryService =
        SqliteMemoryService(
            databasePath = appPaths.databasePath(SqliteMemoryService.DATABASE_NAME),
            embeddingRuntime = embeddingRuntime,
        )
}

fun createDesktopGraph(
    vaultDirectory: File? = null,
    defaultVaultDirectory: File? = null,
    appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    appPaths: AppPaths = AppPaths(),
): Pair<LoomaGraph, DesktopVaultProvider> {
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
    )
    return LoomaGraph.create(bindings) to provider
}

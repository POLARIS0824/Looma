package com.example.looma.feature.search.data.semantic

import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.work.BackgroundWorkKind
import com.example.looma.core.work.DesktopWorkIntentStore
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.core.work.DesktopWorkState
import com.example.looma.core.work.PersistedWorkIntent
import com.example.looma.core.work.UniqueWorkPolicy
import com.example.looma.core.work.WorkProgressThrottler
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopSemanticWorkPort(
    private val runner: DesktopWorkRunner,
    private val currentVault: Flow<Vault?>,
    private val requireCurrentVault: suspend () -> Vault,
    private val storeProvider: () -> PassageVectorStore,
    private val modelIsReady: suspend () -> Boolean,
    private val downloadModel: (suspend (suspend (Int) -> Unit) -> Unit)? = null,
    private val rebuildIndex: suspend (SemanticVaultTarget, Boolean, suspend (Int, Int) -> Unit) -> Unit,
    override val supported: Boolean = true,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val intentStore: DesktopWorkIntentStore? = null,
) : SemanticWorkPort {
    constructor(
        runner: DesktopWorkRunner,
        currentVault: Flow<Vault?>,
        requireCurrentVault: suspend () -> Vault,
        store: PassageVectorStore,
        modelIsReady: suspend () -> Boolean,
        downloadModel: (suspend (suspend (Int) -> Unit) -> Unit)? = null,
        rebuildIndex: suspend (SemanticVaultTarget, Boolean, suspend (Int, Int) -> Unit) -> Unit,
        supported: Boolean = true,
        timeSource: TimeSource = TimeSource.Monotonic,
        intentStore: DesktopWorkIntentStore? = null,
    ) : this(
        runner = runner,
        currentVault = currentVault,
        requireCurrentVault = requireCurrentVault,
        storeProvider = { store },
        modelIsReady = modelIsReady,
        downloadModel = downloadModel,
        rebuildIndex = rebuildIndex,
        supported = supported,
        timeSource = timeSource,
        intentStore = intentStore,
    )

    private val scheduling = Mutex()
    private val modelVersion = MutableStateFlow(0)

    override val modelState: Flow<SemanticWorkState>
        get() = if (supported) {
            combine(runner.observe(MODEL_WORK_NAME), modelVersion) { state, _ ->
                val active = state is DesktopWorkState.Queued || state is DesktopWorkState.Running
                val ready = !active && modelIsReady()
                if (ready) SemanticWorkState.Ready else state.toSemanticWorkState(false)
            }.distinctUntilChanged()
        } else {
            flowOf(SemanticWorkState.Unavailable)
        }

    override val indexState: Flow<SemanticWorkState> = currentVaultWork(SemanticWorkState.Unavailable) { vault, state ->
        indexStateOf(vault, state)
    }

    override val hasIndex: Flow<Boolean> = currentVaultWork(false) { vault, _ ->
        storeProvider().hasDocuments(vault.id)
    }

    override suspend fun enqueueDownload() {
        check(supported)
        if (modelIsReady()) {
            notifyModelChanged()
            return
        }
        val downloader = downloadModel ?: run {
            notifyModelChanged()
            return
        }
        if (intentStore != null) {
            withContext(Dispatchers.IO) {
                intentStore.upsert(
                    PersistedWorkIntent(
                        key = MODEL_WORK_NAME,
                        kind = BackgroundWorkKind.SemanticModelDownload.name,
                        title = MODEL_WORK_NAME,
                        requiresNetwork = true,
                    ),
                )
            }
        }
        runner.enqueue(
            key = MODEL_WORK_NAME,
            policy = UniqueWorkPolicy.KEEP,
            kind = BackgroundWorkKind.SemanticModelDownload,
            title = MODEL_WORK_NAME,
            requiresNetwork = true,
        ) { reporter ->
            val throttler = WorkProgressThrottler<Unit>(timeSource = timeSource)
            downloader { completed ->
                if (throttler.shouldEmit(Unit, completed, 100)) {
                    reporter.report(completed = completed, total = 100, phase = null)
                }
            }
        }
    }

    override suspend fun cancelDownload() {
        runner.cancel(MODEL_WORK_NAME)
        if (intentStore != null) {
            withContext(Dispatchers.IO) {
                intentStore.remove(MODEL_WORK_NAME)
            }
        }
    }

    override suspend fun notifyModelChanged() {
        runner.prune(MODEL_WORK_NAME)
        modelVersion.update { it + 1 }
    }

    override suspend fun enqueueIndex() = scheduling.withLock {
        check(supported)
        val vault = requireCurrentVault()
        if (!modelIsReady()) throw SemanticModelMissingException()
        val key = indexName(vault)
        val title = vault.name.ifBlank { key }
        withContext(Dispatchers.IO) {
            storeProvider().enable(vault.id)
            intentStore?.upsert(
                PersistedWorkIntent(
                    key = key,
                    kind = BackgroundWorkKind.SemanticIndex.name,
                    title = title,
                    requiresNetwork = false,
                    payload = mapOf(
                        PAYLOAD_VAULT_ID to vault.id.value,
                        PAYLOAD_VAULT_ROOT_PATH to vault.rootPath,
                        PAYLOAD_VAULT_NAME to vault.name,
                        PAYLOAD_INCREMENTAL to false.toString(),
                    ),
                ),
            )
        }
        val target = SemanticVaultTarget(vault)
        runner.enqueue(
            key = key,
            policy = UniqueWorkPolicy.REPLACE,
            kind = BackgroundWorkKind.SemanticIndex,
            title = title,
        ) { reporter ->
            val throttler = WorkProgressThrottler<Unit>(timeSource = timeSource)
            rebuildIndex(target, false) { completed, total ->
                if (throttler.shouldEmit(Unit, completed, total)) {
                    reporter.report(completed = completed, total = total, phase = null)
                }
            }
        }
        Unit
    }

    override suspend fun enqueueUpdates(vault: Vault) = scheduling.withLock {
        if (!withContext(Dispatchers.IO) { storeProvider().enabled(vault.id) }) return@withLock
        val name = indexName(vault)
        if (runner.hasQueued(name)) return@withLock
        val title = vault.name.ifBlank { name }
        if (intentStore != null) {
            withContext(Dispatchers.IO) {
                val existing = intentStore.get(name)
                val keepFullIndex = existing != null && existing.payload[PAYLOAD_INCREMENTAL] == false.toString()
                if (!keepFullIndex) {
                    intentStore.upsert(
                        PersistedWorkIntent(
                            key = name,
                            kind = BackgroundWorkKind.SemanticIndex.name,
                            title = title,
                            requiresNetwork = false,
                            payload = mapOf(
                                PAYLOAD_VAULT_ID to vault.id.value,
                                PAYLOAD_VAULT_ROOT_PATH to vault.rootPath,
                                PAYLOAD_VAULT_NAME to vault.name,
                                PAYLOAD_INCREMENTAL to true.toString(),
                            ),
                        ),
                    )
                }
            }
        }
        val target = SemanticVaultTarget(vault)
        runner.enqueue(
            key = name,
            policy = UniqueWorkPolicy.APPEND_OR_REPLACE,
            kind = BackgroundWorkKind.SemanticIndex,
            title = title,
        ) { reporter ->
            val throttler = WorkProgressThrottler<Unit>(timeSource = timeSource)
            rebuildIndex(target, true) { completed, total ->
                if (throttler.shouldEmit(Unit, completed, total)) {
                    reporter.report(completed = completed, total = total, phase = null)
                }
            }
        }
        Unit
    }

    override suspend fun cancelIndex() {
        val vault = currentVault.first() ?: return
        cancelIndex(vault.id)
    }

    override suspend fun cancelIndex(vaultId: VaultId) = scheduling.withLock {
        val key = indexName(vaultId)
        withContext(Dispatchers.IO) {
            storeProvider().disable(vaultId)
            intentStore?.remove(key)
        }
        runner.cancel(key)
        Unit
    }

    private fun <T> currentVaultWork(empty: T, read: (Vault, DesktopWorkState) -> T): Flow<T> =
        currentVault.distinctUntilChanged().flatMapLatest { vault ->
            if (!supported || vault == null) return@flatMapLatest flowOf(empty)
            combine(runner.observe(indexName(vault)), modelVersion) { state, _ ->
                withContext(Dispatchers.IO) { read(vault, state) }
            }
        }.distinctUntilChanged()

    private fun indexStateOf(vault: Vault, state: DesktopWorkState): SemanticWorkState {
        if (state is DesktopWorkState.Running) {
            return SemanticWorkState.Running(completed = state.completed, total = state.total)
        }
        if (state == DesktopWorkState.Queued) {
            return SemanticWorkState.Queued
        }
        val status = storeProvider().vaultStatus(vault.id)
        if (status.completed) {
            if (!status.enabled) return SemanticWorkState.Cancelled
            return if (!status.initialized || status.hasPending || status.partial) {
                SemanticWorkState.Partial
            } else {
                SemanticWorkState.Ready
            }
        }
        if (state is DesktopWorkState.Failed) return SemanticWorkState.Failed
        if (state is DesktopWorkState.Cancelled) return SemanticWorkState.Cancelled
        return SemanticWorkState.Idle
    }

    private fun DesktopWorkState.toSemanticWorkState(ready: Boolean): SemanticWorkState = when (this) {
        DesktopWorkState.Queued -> SemanticWorkState.Queued
        is DesktopWorkState.Running -> SemanticWorkState.Running(completed = completed, total = total)
        is DesktopWorkState.Failed -> SemanticWorkState.Failed
        is DesktopWorkState.Cancelled -> SemanticWorkState.Cancelled
        DesktopWorkState.Idle, DesktopWorkState.Succeeded ->
            if (ready) SemanticWorkState.Ready else SemanticWorkState.Idle
    }

    private fun indexName(vault: Vault) = indexName(vault.id)

    private fun indexName(vaultId: VaultId) = "semantic-index-${vaultId.value}"

    companion object {
        const val MODEL_WORK_NAME = "semantic-embedding-model"
        const val PAYLOAD_VAULT_ID = "vaultId"
        const val PAYLOAD_VAULT_ROOT_PATH = "vaultRootPath"
        const val PAYLOAD_VAULT_NAME = "vaultName"
        const val PAYLOAD_INCREMENTAL = "incremental"
    }
}

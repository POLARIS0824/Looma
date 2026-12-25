package com.example.looma.feature.search.data.semantic

import android.content.Context
import android.os.Process
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.example.looma.core.localmodel.ModelFileDownloader
import com.example.looma.core.localmodel.selectWorkInfo
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.vault.VaultRepository
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
internal class SemanticSearchWork(
    context: Context,
    private val vaults: VaultRepository,
    private val modelFiles: ModelFileDownloader,
    private val store: PassageVectorStore,
) : SemanticWorkPort {
    private val scheduling = Mutex()
    private val manager by lazy { WorkManager.getInstance(context) }
    private val modelVersion = MutableStateFlow(0)

    override val supported: Boolean get() = Process.is64Bit()

    override val modelState: Flow<SemanticWorkState>
        get() = if (supported) {
            combine(observe(MODEL_WORK_NAME), modelVersion) { jobs, _ ->
                val info = selectWorkInfo(jobs) { it.state }
                val ready = (info == null || info.state.isFinished) && modelIsReady()
                if (ready) SemanticWorkState.Ready else info.state(false)
            }.distinctUntilChanged()
        } else {
            flowOf(SemanticWorkState.Unavailable)
        }

    override val indexState: Flow<SemanticWorkState> = currentVaultWork(SemanticWorkState.Unavailable) { vault, jobs ->
        indexStateOf(vault, jobs)
    }

    override val hasIndex: Flow<Boolean> = currentVaultWork(false) { vault, _ ->
        store.hasDocuments(vault.id)
    }

    override suspend fun enqueueDownload() {
        check(supported)
        if (modelIsReady()) return
        val request = OneTimeWorkRequestBuilder<SemanticModelDownloadWorker>()
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .build()
        manager.enqueueUniqueWork(MODEL_WORK_NAME, ExistingWorkPolicy.KEEP, request).await()
    }

    override suspend fun cancelDownload() {
        manager.cancelUniqueWork(MODEL_WORK_NAME).await()
    }

    override suspend fun notifyModelChanged() {
        manager.pruneWork().await()
        modelVersion.update { it + 1 }
    }

    override suspend fun enqueueIndex() = scheduling.withLock {
        check(supported)
        val vault = vaults.requireCurrentVault()
        if (!modelIsReady()) throw SemanticModelMissingException()
        withContext(Dispatchers.IO) { store.enable(vault.id) }
        val request = OneTimeWorkRequestBuilder<SemanticVaultIndexWorker>()
            .setInputData(workDataOf(VAULT_ID to vault.id.value, VAULT_PATH to vault.rootPath))
            .build()
        manager.enqueueUniqueWork(indexName(vault), ExistingWorkPolicy.REPLACE, request).await()
        Unit
    }

    override suspend fun enqueueUpdates(vault: Vault) = scheduling.withLock {
        if (!withContext(Dispatchers.IO) { store.enabled(vault.id) }) return@withLock
        val name = indexName(vault)
        val jobs = manager.getWorkInfosForUniqueWorkFlow(name).first()
        if (jobs.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }) return@withLock
        val request = OneTimeWorkRequestBuilder<SemanticVaultIndexWorker>()
            .setInputData(workDataOf(VAULT_ID to vault.id.value, VAULT_PATH to vault.rootPath, INCREMENTAL to true))
            .build()
        manager.enqueueUniqueWork(name, ExistingWorkPolicy.APPEND_OR_REPLACE, request).await()
        Unit
    }

    override suspend fun cancelIndex() {
        val vault = vaults.currentVault.first() ?: return
        cancelIndex(vault.id)
    }

    override suspend fun cancelIndex(vaultId: VaultId) = scheduling.withLock {
        withContext(Dispatchers.IO) { store.disable(vaultId) }
        manager.cancelUniqueWork(indexName(vaultId)).await()
        Unit
    }

    private suspend fun modelIsReady(): Boolean = withContext(Dispatchers.IO) {
        val spec = EmbeddingModelCatalog.MODEL
        try {
            modelFiles.exists(spec) && modelFiles.open(spec) != null
        } catch (_: IOException) {
            false
        }
    }

    private fun <T> currentVaultWork(empty: T, read: (Vault, List<WorkInfo>) -> T): Flow<T> =
        vaults.currentVault.distinctUntilChanged().flatMapLatest { vault ->
            if (!supported || vault == null) return@flatMapLatest flowOf(empty)
            observe(indexName(vault)).map { jobs ->
                withContext(Dispatchers.IO) { read(vault, jobs) }
            }
        }.distinctUntilChanged()

    private fun observe(name: String): Flow<List<WorkInfo>> = manager.getWorkInfosForUniqueWorkFlow(name)

    private fun indexStateOf(vault: Vault, jobs: List<WorkInfo>): SemanticWorkState {
        jobs.firstOrNull { it.state == WorkInfo.State.RUNNING }?.let { running ->
            return SemanticWorkState.Running(
                completed = running.progress.getInt(COMPLETED, 0),
                total = running.progress.getInt(TOTAL, 0),
            )
        }
        if (jobs.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }) {
            return SemanticWorkState.Queued
        }
        val status = store.vaultStatus(vault.id)
        if (status.completed) {
            if (!status.enabled) return SemanticWorkState.Cancelled
            return if (!status.initialized || status.hasPending || status.partial) {
                SemanticWorkState.Partial
            } else {
                SemanticWorkState.Ready
            }
        }
        if (jobs.any { it.state == WorkInfo.State.FAILED && !it.outputData.getBoolean(VAULT_CHANGED, false) }) {
            return SemanticWorkState.Failed
        }
        val cancelled = jobs.any { job ->
            job.state == WorkInfo.State.CANCELLED ||
                (job.state == WorkInfo.State.FAILED && job.outputData.getBoolean(VAULT_CHANGED, false))
        }
        if (cancelled) return SemanticWorkState.Cancelled
        return SemanticWorkState.Idle
    }

    private fun WorkInfo?.state(ready: Boolean): SemanticWorkState = when (this?.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> SemanticWorkState.Queued
        WorkInfo.State.RUNNING -> SemanticWorkState.Running(
            completed = progress.getInt(COMPLETED, 0),
            total = progress.getInt(TOTAL, 0),
        )
        WorkInfo.State.FAILED -> if (outputData.getBoolean(VAULT_CHANGED, false)) {
            SemanticWorkState.Cancelled
        } else {
            SemanticWorkState.Failed
        }
        WorkInfo.State.CANCELLED -> SemanticWorkState.Cancelled
        else -> if (ready) SemanticWorkState.Ready else SemanticWorkState.Idle
    }

    private fun indexName(vault: Vault) = indexName(vault.id)

    private fun indexName(vaultId: VaultId) = "semantic-index-${vaultId.value}"

    companion object {
        private const val MODEL_WORK_NAME = "semantic-embedding-model"
        const val INCREMENTAL = "incremental"
        const val VAULT_ID = "vault_id"
        const val VAULT_PATH = "vault_path"
        const val VAULT_CHANGED = "vault_changed"
        const val COMPLETED = "completed"
        const val TOTAL = "total"
    }
}

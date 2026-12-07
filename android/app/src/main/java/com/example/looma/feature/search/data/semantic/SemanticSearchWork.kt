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
import com.example.looma.core.localmodel.EmbeddingBackend
import com.example.looma.core.localmodel.ModelFileDownloader
import com.example.looma.core.localmodel.selectWorkInfo
import com.example.looma.core.model.Vault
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
    private val embeddingBackend: Flow<EmbeddingBackend>,
) {
    private val scheduling = Mutex()
    private val manager by lazy { WorkManager.getInstance(context) }
    private val modelVersion = MutableStateFlow(0)

    val supported: Boolean get() = Process.is64Bit()

    val modelState: Flow<SemanticWorkState>
        get() = if (supported) {
            combine(observe(MODEL_WORK_NAME), modelVersion, embeddingBackend) { info, _, backend ->
                val ready = (info == null || info.state.isFinished) && modelIsReady(backend)
                if (ready) SemanticWorkState.Ready else info.state(false)
            }.distinctUntilChanged()
        } else {
            flowOf(SemanticWorkState.Unavailable)
        }

    val indexState: Flow<SemanticWorkState> = currentVaultWork(SemanticWorkState.Unavailable) { vault, info ->
        val status = store.vaultStatus(vault.id)
        val state = info.state(status.completed)
        if (state == SemanticWorkState.Ready &&
            (!status.initialized || status.hasPending || status.partial)
        ) {
            SemanticWorkState.Partial
        } else {
            state
        }
    }

    val hasIndex: Flow<Boolean> = currentVaultWork(false) { vault, _ ->
        store.hasDocuments(vault.id)
    }

    suspend fun enqueueDownload(backend: EmbeddingBackend) {
        check(supported)
        if (modelIsReady(backend)) return
        val request = OneTimeWorkRequestBuilder<SemanticModelDownloadWorker>()
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .build()
        manager.enqueueUniqueWork(MODEL_WORK_NAME, ExistingWorkPolicy.KEEP, request).await()
    }

    suspend fun cancelDownload() {
        manager.cancelUniqueWork(MODEL_WORK_NAME).await()
    }

    suspend fun notifyModelChanged() {
        manager.pruneWork().await()
        modelVersion.update { it + 1 }
    }

    suspend fun enqueueIndex(backend: EmbeddingBackend) = scheduling.withLock {
        check(supported)
        val vault = vaults.requireCurrentVault()
        if (!modelIsReady(backend)) throw SemanticModelMissingException()
        withContext(Dispatchers.IO) { store.enable(vault.id) }
        val request = OneTimeWorkRequestBuilder<SemanticVaultIndexWorker>()
            .setInputData(workDataOf(VAULT_ID to vault.id.value, VAULT_PATH to vault.rootPath))
            .build()
        manager.enqueueUniqueWork(indexName(vault), ExistingWorkPolicy.REPLACE, request).await()
        Unit
    }

    suspend fun enqueueUpdates(vault: Vault) = scheduling.withLock {
        val name = indexName(vault)
        val jobs = manager.getWorkInfosForUniqueWorkFlow(name).first()
        if (jobs.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }) return@withLock
        val request = OneTimeWorkRequestBuilder<SemanticVaultIndexWorker>()
            .setInputData(workDataOf(VAULT_ID to vault.id.value, VAULT_PATH to vault.rootPath, INCREMENTAL to true))
            .build()
        manager.enqueueUniqueWork(name, ExistingWorkPolicy.APPEND_OR_REPLACE, request).await()
        Unit
    }

    suspend fun cancelIndex() = scheduling.withLock {
        val vault = vaults.currentVault.first() ?: return@withLock
        manager.cancelUniqueWork(indexName(vault)).await()
        Unit
    }

    private suspend fun modelIsReady(backend: EmbeddingBackend): Boolean = withContext(Dispatchers.IO) {
        val spec = EmbeddingModelCatalog.resolve(backend)
        try {
            modelFiles.exists(spec) && modelFiles.open(spec) != null
        } catch (_: IOException) {
            false
        }
    }

    private fun <T> currentVaultWork(empty: T, read: (Vault, WorkInfo?) -> T): Flow<T> =
        vaults.currentVault.distinctUntilChanged().flatMapLatest { vault ->
            if (!supported || vault == null) return@flatMapLatest flowOf(empty)
            observe(indexName(vault)).map { info ->
                withContext(Dispatchers.IO) { read(vault, info) }
            }
        }.distinctUntilChanged()

    private fun observe(name: String): Flow<WorkInfo?> =
        manager.getWorkInfosForUniqueWorkFlow(name).map { jobs ->
            selectWorkInfo(jobs) { it.state }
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

    private fun indexName(vault: Vault) = "semantic-index-${vault.id.value}"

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

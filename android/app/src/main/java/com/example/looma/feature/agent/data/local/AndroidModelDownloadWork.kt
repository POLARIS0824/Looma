package com.example.looma.feature.agent.data.local

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.example.looma.core.localmodel.ModelDownloadWorkPort
import com.example.looma.core.localmodel.ModelDownloadWorkState
import com.example.looma.core.localmodel.selectWorkInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal class AndroidModelDownloadWork(context: Context) : ModelDownloadWorkPort {
    private val manager by lazy { WorkManager.getInstance(context) }

    override suspend fun enqueueDownload(modelId: String) {
        val request = OneTimeWorkRequestBuilder<GenerationModelDownloadWorker>()
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setInputData(workDataOf(GenerationModelDownloadWorker.MODEL_ID to modelId))
            .build()
        manager.enqueueUniqueWork(workName(modelId), ExistingWorkPolicy.KEEP, request).await()
    }

    override suspend fun cancelDownload(modelId: String) {
        manager.cancelUniqueWork(workName(modelId)).await()
    }

    override fun observeDownload(modelId: String): Flow<ModelDownloadWorkState> =
        manager.getWorkInfosForUniqueWorkFlow(workName(modelId)).map { list ->
            val info = selectWorkInfo(list) { it.state }
            when (info?.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> ModelDownloadWorkState.Queued
                WorkInfo.State.RUNNING -> ModelDownloadWorkState.Running(
                    info.progress.getInt(GenerationModelDownloadWorker.PROGRESS, 0),
                )
                WorkInfo.State.SUCCEEDED -> ModelDownloadWorkState.Succeeded
                WorkInfo.State.FAILED -> ModelDownloadWorkState.Failed
                WorkInfo.State.CANCELLED -> ModelDownloadWorkState.Cancelled
                null -> ModelDownloadWorkState.Idle
            }
        }.distinctUntilChanged()

    internal fun workName(modelId: String) = "generation-model-$modelId"
}

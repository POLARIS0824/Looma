package com.example.looma.core.localmodel

import kotlinx.coroutines.flow.Flow

sealed interface ModelDownloadWorkState {
    data object Idle : ModelDownloadWorkState
    data object Queued : ModelDownloadWorkState
    data class Running(val progress: Int) : ModelDownloadWorkState
    data object Succeeded : ModelDownloadWorkState
    data object Failed : ModelDownloadWorkState
    data object Cancelled : ModelDownloadWorkState
}

interface ModelDownloadWorkPort {
    suspend fun enqueueDownload(modelId: String)
    suspend fun cancelDownload(modelId: String)
    fun observeDownload(modelId: String): Flow<ModelDownloadWorkState>
}

package com.example.looma.feature.agent.domain

import androidx.compose.runtime.Immutable

sealed interface LocalModelState {
    data object NotDownloaded : LocalModelState

    data class Downloading(val fraction: Float) : LocalModelState

    data object Ready : LocalModelState

    data object Failed : LocalModelState
}

enum class LocalImportState {
    Idle,
    Running,
    Failed,
}

@Immutable
data class LocalModelEntry(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val description: String?,
    val recommended: Boolean,
    val fitsDevice: Boolean,
    val state: LocalModelState,
)

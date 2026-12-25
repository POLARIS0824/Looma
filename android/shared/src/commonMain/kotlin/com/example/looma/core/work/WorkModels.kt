package com.example.looma.core.work

enum class UniqueWorkPolicy {
    KEEP,
    REPLACE,
    APPEND_OR_REPLACE,
}

enum class BackgroundWorkKind {
    Sync,
    SemanticModelDownload,
    SemanticIndex,
    GenerationModelDownload,
}

sealed interface BackgroundWorkStatus {
    data object Queued : BackgroundWorkStatus
    data class Running(
        val completed: Int = 0,
        val total: Int = 0,
        val label: String? = null,
    ) : BackgroundWorkStatus
}

data class ActiveBackgroundWork(
    val key: String,
    val kind: BackgroundWorkKind,
    val title: String,
    val status: BackgroundWorkStatus,
    val cancel: suspend () -> Unit,
)

interface NonRetryableWorkException

interface VaultChangedWorkException : NonRetryableWorkException

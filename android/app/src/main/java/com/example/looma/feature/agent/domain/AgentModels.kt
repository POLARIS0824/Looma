package com.example.looma.feature.agent.domain

import com.example.looma.core.model.NoteId

enum class AgentFailure {
    INVALID_CONFIGURATION,
    AUTHENTICATION,
    RATE_LIMITED,
    REQUEST_REJECTED,
    SERVER_ERROR,
    TIMEOUT,
    NETWORK,
    EMPTY_RESPONSE,
    PROVIDER_ERROR,
    STORAGE,
    SAVE_FAILED,
    UNKNOWN,
}

enum class AgentMessageRole {
    USER,
    ASSISTANT,
}

enum class AgentToolStatus {
    RUNNING,
    SUCCEEDED,
    FAILED,
}

data class AgentToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val output: String? = null,
    val status: AgentToolStatus = AgentToolStatus.RUNNING,
) {
    val isRunning: Boolean get() = status == AgentToolStatus.RUNNING
    val isError: Boolean get() = status == AgentToolStatus.FAILED
}

data class AgentMessage(
    val id: Long,
    val role: AgentMessageRole,
    val text: String,
    val thinking: String = "",
    val tools: List<AgentToolCall> = emptyList(),
    val failure: AgentFailure? = null,
    val cancelled: Boolean = false,
    val savedNoteId: NoteId? = null,
)

data class AgentModelSelection(
    val connectionId: String,
    val connectionName: String,
    val preset: ProviderPreset,
    val modelId: String,
    val effort: ThinkingEffort,
    val efforts: List<ThinkingEffort>,
)

data class AgentUiState(
    val loaded: Boolean = false,
    val vaultName: String = "",
    val models: List<AgentModelOption> = emptyList(),
    val selection: AgentModelSelection? = null,
    val messages: List<AgentMessage> = emptyList(),
    val running: Boolean = false,
    val showModelSheet: Boolean = false,
    val savingAnswer: Boolean = false,
    val answerSaveFailure: AgentFailure? = null,
)

object AgentToolNames {
    const val SEARCH_NOTES = "search_notes"
    const val READ_NOTE = "read_note"
    const val SEMANTIC_SEARCH = "semantic_search"
}

internal class ModelRequestException(
    val failure: AgentFailure,
    cause: Throwable? = null,
) : RuntimeException(failure.name, cause)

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
    val tools: List<AgentToolCall> = emptyList(),
    val failure: AgentFailure? = null,
    val cancelled: Boolean = false,
    val savedNoteId: NoteId? = null,
)

data class AgentConfigSummary(
    val baseUrl: String = "",
    val model: String = "",
    val hasApiKey: Boolean = false,
    val apiKeyUnavailable: Boolean = false,
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank() && hasApiKey
}

enum class AgentTestPhase {
    IDLE,
    TESTING,
    SUCCEEDED,
    FAILED,
}

data class AgentTestStatus(
    val phase: AgentTestPhase = AgentTestPhase.IDLE,
    val failure: AgentFailure? = null,
)

data class AgentUiState(
    val loaded: Boolean = false,
    val vaultName: String = "",
    val config: AgentConfigSummary = AgentConfigSummary(),
    val messages: List<AgentMessage> = emptyList(),
    val running: Boolean = false,
    val showConfiguration: Boolean = false,
    val configError: AgentConfigError? = null,
    val saving: Boolean = false,
    val savingAnswer: Boolean = false,
    val answerSaveFailure: AgentFailure? = null,
    val test: AgentTestStatus = AgentTestStatus(),
)

object AgentToolNames {
    const val SEARCH_NOTES = "search_notes"
    const val READ_NOTE = "read_note"
    const val SEMANTIC_SEARCH = "semantic_search"
}

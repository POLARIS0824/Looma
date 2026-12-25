package com.example.looma.feature.agent.domain

import com.example.looma.core.model.NoteId

enum class AgentFailure {
    INVALID_CONFIGURATION,
    MODEL_NOT_INSTALLED,
    LOCAL_MODEL_ERROR,
    OUT_OF_MEMORY,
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
    val preset: ProviderPreset?,
    val modelId: String,
    val displayName: String = modelId,
    val effort: ThinkingEffort,
    val efforts: List<ThinkingEffort>,
    val isLocal: Boolean = connectionId == ON_DEVICE_CONNECTION_ID,
) {
    val connectionLabel: AgentModelLabel
        get() = if (isLocal) AgentModelLabel.OnDevice else AgentModelLabel.Text(connectionName)

    val displayLabel: AgentModelLabel
        get() = if (isLocal && displayName.isBlank()) {
            AgentModelLabel.ImportedModel
        } else {
            AgentModelLabel.Text(displayName)
        }
}

data class AgentSessionSummary(
    val sessionId: String,
    val title: String,
    val updatedAtMillis: Long,
)

data class AgentSkillInfo(
    val name: String,
    val description: String,
    val isBuiltIn: Boolean,
    val enabled: Boolean,
)

data class AgentUiState(
    val loaded: Boolean = false,
    val vaultName: String = "",
    val models: List<AgentModelOption> = emptyList(),
    val selection: AgentModelSelection? = null,
    val currentSessionId: String? = null,
    val sessions: List<AgentSessionSummary> = emptyList(),
    val skills: List<AgentSkillInfo> = emptyList(),
    val messages: List<AgentMessage> = emptyList(),
    val running: Boolean = false,
    val showModelSheet: Boolean = false,
    val showHistorySheet: Boolean = false,
    val showSkillsSheet: Boolean = false,
    val savingAnswer: Boolean = false,
    val answerSaveFailure: AgentFailure? = null,
)

object AgentToolNames {
    const val SEARCH_NOTES = "search_notes"
    const val READ_NOTE = "read_note"
    const val SEMANTIC_SEARCH = "semantic_search"
    const val LIST_SKILLS = "list_skills"
    const val LOAD_SKILL = "load_skill"
    const val LOAD_SKILL_RESOURCE = "load_skill_resource"
    const val LOAD_MEMORY = "load_memory"
}

internal class ModelRequestException(
    val failure: AgentFailure,
    cause: Throwable? = null,
) : RuntimeException(failure.name, cause)

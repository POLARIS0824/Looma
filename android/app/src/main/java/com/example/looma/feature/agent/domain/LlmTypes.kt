package com.example.looma.feature.agent.domain


enum class LlmRole {
    SYSTEM,
    USER,
    MODEL,
    TOOL,
}

enum class LlmFinishReason {
    STOP,
    TOOL_CALLS,
    MAX_TOKENS,
    SAFETY,
    MALFORMED_FUNCTION_CALL,
    OTHER,
}

data class ToolSpec(
    val name: String,
    val description: String,
    val parametersSchemaJson: String,
)

data class LlmToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val thoughtSignature: String? = null,
)

data class LlmReasoningBlock(
    val text: String = "",
    val signature: String? = null,
    val redactedData: String? = null,
)

data class LlmMessage(
    val role: LlmRole,
    val content: String,
    val toolCalls: List<LlmToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val isToolError: Boolean = false,
    val reasoning: List<LlmReasoningBlock> = emptyList(),
)

sealed interface LlmEvent {
    data class TextDelta(val text: String) : LlmEvent

    data class ThinkingDelta(val text: String) : LlmEvent

    data class ToolCall(val call: LlmToolCall) : LlmEvent

    data class Finished(
        val reason: LlmFinishReason?,
        val reasoningBlocks: List<LlmReasoningBlock> = emptyList(),
    ) : LlmEvent

    data class Failed(val failure: AgentFailure) : LlmEvent
}

internal class ModelRequestException(
    val failure: AgentFailure,
    cause: Throwable? = null,
) : RuntimeException(failure.name, cause)


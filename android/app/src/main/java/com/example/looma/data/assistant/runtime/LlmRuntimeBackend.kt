package com.example.looma.data.assistant.runtime

import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.tools.ToolSpec
import kotlinx.coroutines.flow.Flow

internal enum class LlmRole { System, User, Model, Tool }

internal enum class LlmFinishReason {
    STOP,
    TOOL_CALLS,
    MAX_TOKENS,
    SAFETY,
    MALFORMED_FUNCTION_CALL,
    OTHER,
}

internal data class LlmToolCall(
    val id: String = "",
    val name: String,
    val argumentsJson: String = "{}",
    val thoughtSignature: String? = null,
)

internal data class LlmReasoningBlock(
    val text: String = "",
    val signature: String? = null,
    val redactedData: String? = null,
)

internal data class LlmMessage(
    val role: LlmRole,
    val content: String,
    val toolCalls: List<LlmToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val isToolError: Boolean = false,
    val reasoning: List<LlmReasoningBlock> = emptyList(),
)

internal data class LlmGenerateRequest(
    val modelId: String,
    val messages: List<LlmMessage>,
    val systemInstruction: String? = null,
    val tools: List<ToolSpec> = emptyList(),
    val maxOutputTokens: Int? = null,
    val responseMimeType: String? = null,
    val thinkingEffort: ThinkingEffort? = null,
    val ephemeral: Boolean = false,
)

internal data class LlmGenerateResponse(
    val text: String = "",
    val thinking: String = "",
    val toolCalls: List<LlmToolCall> = emptyList(),
    val finishReason: LlmFinishReason? = null,
    val reasoning: List<LlmReasoningBlock> = emptyList(),
)

internal data class LlmStreamChunk(
    val text: String = "",
    val thinking: String = "",
    val toolCalls: List<LlmToolCall> = emptyList(),
    val finishReason: LlmFinishReason? = null,
    val done: Boolean = false,
    val reasoning: List<LlmReasoningBlock> = emptyList(),
)

internal data class LlmError(
    val code: String,
    val message: String? = null,
) {
    companion object {
        const val OFFLINE = "offline"
        const val QUOTA_EXCEEDED = "quota_exceeded"
        const val UNAVAILABLE = "unavailable"
        const val AUTH_FAILED = "auth_failed"
        const val APP_CHECK_FAILED = "app_check_failed"
        const val FAILED = "failed"
    }
}

internal data class LlmMetadata(
    val attributes: Map<String, String> = emptyMap(),
)

internal sealed interface LlmResult<out T> {
    data class Success<T>(val value: T, val metadata: LlmMetadata = LlmMetadata()) : LlmResult<T>
    data class Failure(val error: LlmError) : LlmResult<Nothing>
}

internal interface LlmRuntimeBackend {
    val modelId: String
    val sessionKey: String get() = modelId
    val contextBudgetChars: Int
    val maxContextTokens: Int
    val supportsStatefulSession: Boolean get() = false
    val supportsNativeToolCalling: Boolean get() = false

    suspend fun generate(request: LlmGenerateRequest): LlmResult<LlmGenerateResponse>
    fun generateStream(request: LlmGenerateRequest): Flow<LlmResult<LlmStreamChunk>>
    suspend fun resetSession() {}
    suspend fun stop() {}
}

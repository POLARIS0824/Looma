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

internal sealed interface LlmError {
    data object Offline : LlmError
    data object QuotaExceeded : LlmError
    data class AuthFailed(val message: String? = null) : LlmError
    data object AppCheckFailed : LlmError
    data object OnDeviceUnavailable : LlmError
    data object OnDeviceBusy : LlmError
    data object OnDeviceDeclined : LlmError
    data object ContextTooLong : LlmError
    data class Failed(val message: String? = null) : LlmError
}

internal class LlmException(val error: LlmError) : Exception(
    when (error) {
        is LlmError.Failed -> error.message
        is LlmError.AuthFailed -> error.message
        else -> error.toString()
    },
)

internal enum class InferenceOrigin { OnDevice, Cloud, LocalFile }

internal enum class RouteReason {
    NeedsTools,
    NeedsMoreContext,
    ComplexReasoning,
    Unverified,
    Language,
    ContextTooLong,
    ConversationUsesCloud,
    OnDeviceUnavailable,
    OnDeviceBusy,
    Offline,
    CloudQuota,
    CloudAppCheck,
}

internal data class InferenceTrace(
    val origin: InferenceOrigin,
    val reason: RouteReason? = null,
)

internal sealed interface LlmEvent {
    data class TextDelta(val text: String) : LlmEvent
    data class ThinkingDelta(val text: String) : LlmEvent
    data class ToolCall(val call: LlmToolCall) : LlmEvent
    data class Trace(val trace: InferenceTrace) : LlmEvent
    data class Finished(
        val reason: LlmFinishReason? = null,
        val reasoning: List<LlmReasoningBlock> = emptyList(),
    ) : LlmEvent
    data class Failed(val error: LlmError) : LlmEvent
}

internal data class ContextLimits(
    val maxInputTokens: Int,
    val maxOutputTokens: Int,
)

internal interface LlmRuntimeBackend {
    val modelId: String
    val sessionKey: String get() = modelId
    val limits: ContextLimits
    val supportsNativeToolCalling: Boolean get() = false

    fun stream(request: LlmGenerateRequest): Flow<LlmEvent>
    suspend fun <T> withTurn(block: suspend () -> T): T = block()
    suspend fun resetSession() {}
    suspend fun stop() {}
}

internal suspend fun Flow<LlmEvent>.collectText(): Result<String> {
    val text = StringBuilder()
    var error: LlmError? = null
    collect { event ->
        when (event) {
            is LlmEvent.TextDelta -> text.append(event.text)
            is LlmEvent.Failed -> error = event.error
            else -> Unit
        }
    }
    return error?.let { Result.failure(LlmException(it)) } ?: Result.success(text.toString().trim())
}

internal object TokenEstimator {
    private const val CHARS_PER_TOKEN = 4

    fun text(value: String?): Int {
        if (value.isNullOrEmpty()) return 0
        var ascii = 0
        var nonAscii = 0
        for (ch in value) {
            if (ch.code < 128) ascii++ else nonAscii++
        }
        return ascii / CHARS_PER_TOKEN + nonAscii
    }

    fun message(message: LlmMessage): Int =
        4 + text(message.content) + text(message.toolName) +
            message.toolCalls.sumOf { 2 + text(it.name) + text(it.argumentsJson) }

    fun conversation(systemInstruction: String?, messages: List<LlmMessage>): Int =
        text(systemInstruction) + messages.sumOf(::message)
}

package com.example.looma.data.assistant.runtime

import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.sessions.CompactionResult

internal data class AgentRequest(
    val question: String,
    val systemInstruction: String? = null,
    val maxSteps: Int = 32,
    val responseMimeType: String? = null,
    val maxOutputTokens: Int? = null,
    val thinkingEffort: ThinkingEffort? = null,
)

internal data class AgentResponse(
    val text: String,
    val thinking: String = "",
    val trace: InferenceTrace? = null,
    val finishReason: LlmFinishReason? = null,
)

internal sealed interface AgentEvent {
    data object LoopInitiated : AgentEvent
    data class StepStarted(val label: String) : AgentEvent
    data class StreamToken(val token: String, val thinking: String = "") : AgentEvent
    data class ToolCallStarted(val toolName: String, val argumentsJson: String, val callId: String = "") : AgentEvent
    data class ToolCallFinished(val toolName: String, val output: String, val isError: Boolean, val callId: String = "") : AgentEvent
    data class ContextCompacted(val result: CompactionResult) : AgentEvent
    data class LoopTerminated(val response: AgentResponse) : AgentEvent
    data object LoopCancelled : AgentEvent
    data class Error(val error: LlmError) : AgentEvent
}

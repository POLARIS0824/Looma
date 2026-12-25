package com.example.looma.feature.agent.data.local

import com.example.looma.feature.agent.domain.ThinkingEffort
import kotlinx.coroutines.flow.Flow

enum class LocalInferenceRole {
    USER,
    MODEL,
    SYSTEM,
    TOOL,
}

data class LocalInferenceMessage(
    val role: LocalInferenceRole,
    val text: String = "",
    val toolCalls: List<LocalInferenceToolCall> = emptyList(),
    val toolResponses: List<Pair<String, String>> = emptyList(),
)

data class LocalInferenceToolCall(
    val name: String,
    val arguments: Map<String, Any?>,
)

data class LocalInferenceChunk(
    val text: String = "",
    val thought: String = "",
    val toolCalls: List<LocalInferenceToolCall> = emptyList(),
)

data class LocalInferenceRequest(
    val modelId: String,
    val effort: ThinkingEffort,
    val systemInstruction: String?,
    val history: List<LocalInferenceMessage>,
    val lastMessage: LocalInferenceMessage,
    val toolDescriptions: List<String>,
)

interface LocalInferenceRuntime {
    fun stream(request: LocalInferenceRequest): Flow<LocalInferenceChunk>

    fun cancelActive()

    suspend fun resetConversation()

    fun supportsThinking(modelId: String): Boolean

    suspend fun <T> withGenerationLease(block: suspend () -> T): T = block()
}

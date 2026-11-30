package com.example.looma.data.assistant.sessions

import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmEvent
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import com.example.looma.data.assistant.tools.ToolSpec
import kotlinx.coroutines.flow.Flow

internal interface LlmSessionManager {
    val backend: LlmRuntimeBackend?
    val systemInstruction: String?
    val messages: List<LlmMessage>

    suspend fun ensureSession(backend: LlmRuntimeBackend, systemInstruction: String? = null)
    suspend fun resetSession()
    suspend fun replaceHistory(messages: List<LlmMessage>)

    fun streamTurn(
        inputMessages: List<LlmMessage>,
        tools: List<ToolSpec> = emptyList(),
        ephemeral: Boolean = false,
        responseMimeType: String? = null,
        maxOutputTokens: Int? = null,
        thinkingEffort: ThinkingEffort? = null,
    ): Flow<LlmEvent>

    suspend fun stopResponse()
}

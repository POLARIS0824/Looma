package com.example.looma.data.assistant.runtime

import com.example.looma.data.assistant.sessions.LlmSessionManager
import com.example.looma.data.assistant.tools.ToolsProvider
import kotlinx.coroutines.flow.Flow

internal interface AgentRuntimeExecutor {
    val sessionManager: LlmSessionManager

    fun executeStream(
        backend: LlmRuntimeBackend,
        request: AgentRequest,
        tools: ToolsProvider? = null,
    ): Flow<AgentEvent>

    suspend fun interrupt()
    suspend fun resetSession()
}

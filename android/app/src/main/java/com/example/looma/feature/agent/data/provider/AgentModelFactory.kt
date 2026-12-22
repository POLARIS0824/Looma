package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.Flow

internal data class AgentModelBinding(
    val connection: ProviderConnection,
    val modelId: String,
    val effort: ThinkingEffort,
    val sessionId: String,
)

internal class AgentModelFactory(
    private val httpClient: HttpClient,
) {
    fun create(binding: () -> AgentModelBinding?): Model = LoomaAdkModel(httpClient, binding)
}

private class LoomaAdkModel(
    private val httpClient: HttpClient,
    private val binding: () -> AgentModelBinding?,
) : Model {
    override val name: String get() = binding()?.modelId ?: "looma"

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> {
        val current = binding() ?: throw ModelRequestException(AgentFailure.INVALID_CONFIGURATION)
        return when (current.connection.protocol) {
            ProviderProtocol.OPENAI_CHAT -> OpenAiChatModel(httpClient, current).generateContent(request, stream)
            ProviderProtocol.ANTHROPIC_MESSAGES ->
                AnthropicMessagesModel(httpClient, current).generateContent(request, stream)
            ProviderProtocol.GEMINI_CONTENT ->
                GeminiContentModel(httpClient, current).generateContent(request, stream)
        }
    }
}

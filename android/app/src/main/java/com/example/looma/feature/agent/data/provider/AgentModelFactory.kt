package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.models.openai.ChatCompletions
import com.google.adk.kt.types.HttpOptions
import io.ktor.client.HttpClient
import java.net.URI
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
            ProviderProtocol.OPENAI_CHAT -> chatCompletions(current).generateContent(request, stream)
            ProviderProtocol.ANTHROPIC_MESSAGES ->
                AnthropicMessagesModel(httpClient, current).generateContent(request, stream)
            ProviderProtocol.GEMINI_CONTENT ->
                GeminiContentModel(httpClient, current).generateContent(request, stream)
        }
    }

    private fun chatCompletions(current: AgentModelBinding): ChatCompletions {
        val connection = current.connection
        val headers = buildMap {
            if (connection.preset == ProviderPreset.OPENROUTER) put("X-OpenRouter-Title", "Looma")
            if (isOpenCode(connection)) put("x-opencode-session", "looma-${current.sessionId}")
        }
        val httpOptions = HttpOptions(
            baseUrl = connection.effectiveBaseUrl(),
            headers = headers.ifEmpty { null },
        )
        return ChatCompletions(
            name = current.modelId,
            apiKey = connection.apiKey.trim().ifEmpty { null },
            httpOptions = httpOptions,
        )
    }

    private fun isOpenCode(connection: ProviderConnection): Boolean {
        if (connection.preset == ProviderPreset.OPENCODE_GO) return true
        val host = runCatching { URI(connection.effectiveBaseUrl()).host }.getOrNull()?.lowercase().orEmpty()
        return host == OPEN_CODE_HOST || host.endsWith(".$OPEN_CODE_HOST")
    }

    private companion object {
        const val OPEN_CODE_HOST = "opencode.ai"
    }
}

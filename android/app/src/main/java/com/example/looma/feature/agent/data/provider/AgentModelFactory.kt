package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.data.local.LiteRtLmAdkModel
import com.example.looma.feature.agent.data.local.LocalInferenceRuntime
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

internal sealed interface ModelRunTarget {
    val modelId: String
    val effort: ThinkingEffort
    val sessionId: String

    data class Remote(val binding: AgentModelBinding) : ModelRunTarget {
        override val modelId: String get() = binding.modelId
        override val effort: ThinkingEffort get() = binding.effort
        override val sessionId: String get() = binding.sessionId
    }

    data class Local(
        override val modelId: String,
        override val effort: ThinkingEffort,
        override val sessionId: String,
    ) : ModelRunTarget
}

internal class AgentModelFactory(
    private val httpClient: HttpClient,
    private val localRuntime: LocalInferenceRuntime,
) {
    fun create(target: () -> ModelRunTarget?): Model = LoomaAdkModel(httpClient, localRuntime, target)
}

private class LoomaAdkModel(
    private val httpClient: HttpClient,
    private val localRuntime: LocalInferenceRuntime,
    private val target: () -> ModelRunTarget?,
) : Model {
    override val name: String get() = target()?.modelId ?: "looma"

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> {
        return when (val current = target() ?: throw ModelRequestException(AgentFailure.INVALID_CONFIGURATION)) {
            is ModelRunTarget.Local -> LiteRtLmAdkModel(
                runtime = localRuntime,
                modelId = current.modelId,
                effort = current.effort,
                name = current.modelId,
            ).generateContent(request, stream)
            is ModelRunTarget.Remote -> when (current.binding.connection.protocol) {
                ProviderProtocol.OPENAI_CHAT ->
                    OpenAiChatModel(httpClient, current.binding).generateContent(request, stream)
                ProviderProtocol.ANTHROPIC_MESSAGES ->
                    AnthropicMessagesModel(httpClient, current.binding).generateContent(request, stream)
                ProviderProtocol.GEMINI_CONTENT ->
                    GeminiContentModel(httpClient, current.binding).generateContent(request, stream)
            }
        }
    }
}

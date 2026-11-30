package com.example.looma.data.assistant.api

import com.example.looma.data.assistant.AnswerModel
import com.example.looma.data.assistant.ApiConnection
import com.example.looma.data.assistant.ConnectionStatus
import com.example.looma.data.assistant.GeneratorAvailability
import com.example.looma.data.assistant.LlmBackendProvider
import com.example.looma.data.assistant.ModelSource
import com.example.looma.data.assistant.ThinkingCapabilities
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.apiModelId
import com.example.looma.data.assistant.runtime.ContextLimits
import com.example.looma.data.assistant.runtime.InferenceOrigin
import com.example.looma.data.assistant.runtime.InferenceTrace
import com.example.looma.data.assistant.runtime.LlmEvent
import com.example.looma.data.assistant.runtime.LlmGenerateRequest
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal class ApiRuntimeBackend(
    private val connection: ApiConnection,
    override val modelId: String,
    override val sessionKey: String,
    private val client: KtorApiClient,
) : LlmRuntimeBackend {
    override val limits = ContextLimits(maxInputTokens = 32_768, maxOutputTokens = 8_192)
    override val supportsNativeToolCalling: Boolean = true
    private val activeJob = AtomicReference<Job?>(null)

    override fun stream(request: LlmGenerateRequest): Flow<LlmEvent> = flow {
        val job = currentCoroutineContext()[Job]
        activeJob.set(job)
        try {
            emit(LlmEvent.Trace(InferenceTrace(InferenceOrigin.Cloud)))
            emitAll(
                client.stream(
                    connection = connection,
                    modelId = modelId,
                    messages = request.messages,
                    systemInstruction = request.systemInstruction,
                    tools = request.tools,
                    maxOutputTokens = request.maxOutputTokens,
                    responseMimeType = request.responseMimeType,
                    thinkingEffort = request.thinkingEffort,
                ),
            )
        } finally {
            activeJob.compareAndSet(job, null)
        }
    }

    override suspend fun stop() {
        activeJob.getAndSet(null)?.cancel()
    }
}

internal class ApiModelProvider(
    private val connections: StateFlow<List<ApiConnection>>,
    private val client: KtorApiClient,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : LlmBackendProvider {
    override val models: StateFlow<List<AnswerModel>> =
        connections
            .map(::toAnswerModels)
            .stateIn(scope, SharingStarted.Eagerly, toAnswerModels(connections.value))

    override fun backend(model: AnswerModel): LlmRuntimeBackend? {
        for (connection in connections.value) {
            if (connection.baseUrl.isBlank()) continue
            val match = connection.models.firstOrNull { apiModel ->
                apiModel.enabled && apiModelId(connection.id, apiModel.id) == model.id
            } ?: continue
            return ApiRuntimeBackend(connection, match.id, model.id, client)
        }
        return null
    }

    private fun toAnswerModels(connections: List<ApiConnection>): List<AnswerModel> =
        connections.flatMap { connection ->
            val availability = if (connection.status == ConnectionStatus.Failed) {
                GeneratorAvailability.Unavailable()
            } else {
                GeneratorAvailability.Ready
            }
            connection.models
                .filter { it.enabled }
                .map { apiModel ->
                    AnswerModel(
                        id = apiModelId(connection.id, apiModel.id),
                        source = ModelSource.Api,
                        efforts = ThinkingCapabilities.effortsForApiModel(connection.provider, apiModel.id),
                        defaultEffort = ThinkingEffort.Off,
                        availability = availability,
                        displayName = apiModel.id,
                        description = connection.name,
                    )
                }
        }
}

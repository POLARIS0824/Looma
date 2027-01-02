package com.example.looma.feature.agent.data.local

import com.example.looma.core.localmodel.DesktopLocalAiUrlValidator
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.feature.agent.data.parseJsonArguments
import com.example.looma.feature.agent.data.provider.NativeModelClient
import com.example.looma.feature.agent.data.provider.ProviderHttpRequest
import com.example.looma.feature.agent.data.provider.hasNonNull
import com.example.looma.feature.agent.data.provider.optArray
import com.example.looma.feature.agent.data.provider.optInt
import com.example.looma.feature.agent.data.provider.optObject
import com.example.looma.feature.agent.data.provider.optPrimitiveString
import com.example.looma.feature.agent.data.provider.optString
import com.example.looma.feature.agent.data.provider.parseJsonObject
import com.example.looma.feature.agent.data.toJsonElement
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ThinkingEffort
import io.ktor.client.HttpClient
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class DesktopLocalInferenceConfig(
    val baseUrl: String,
    val apiKey: String = "",
    val modelIdOverride: String? = null,
    val thinkingModels: Set<String> = emptySet(),
)

class DesktopLocalInferenceRuntime(
    private val session: LocalModelSession,
    private val httpClient: HttpClient? = null,
    private val configProvider: () -> DesktopLocalInferenceConfig? = { null },
    private val delegate: LocalInferenceRuntime? = null,
) : LocalInferenceRuntime {
    @Volatile
    private var activeJob: Job? = null

    override suspend fun <T> withGenerationLease(block: suspend () -> T): T {
        delegate?.let { return it.withGenerationLease(block) }
        return session.leaseGeneration(block)
    }

    override fun supportsThinking(modelId: String): Boolean {
        delegate?.let { return it.supportsThinking(modelId) }
        val config = configProvider() ?: return false
        return modelId in config.thinkingModels || config.thinkingModels.contains("*")
    }

    override fun cancelActive() {
        delegate?.cancelActive()
        activeJob?.cancel(CancellationException("Local inference cancelled"))
    }

    override suspend fun resetConversation() {
        delegate?.resetConversation()
    }

    override fun stream(request: LocalInferenceRequest): Flow<LocalInferenceChunk> {
        delegate?.let { return it.stream(request) }
        return flow {
            val client = httpClient?.let(::NativeModelClient)
                ?: throw ModelRequestException(AgentFailure.MODEL_NOT_INSTALLED)
            val config = configProvider()?.takeIf { it.baseUrl.isNotBlank() }
                ?: throw ModelRequestException(AgentFailure.MODEL_NOT_INSTALLED)
            val baseUrl = DesktopLocalAiUrlValidator.validateBaseUrl(
                config.baseUrl,
                "Inference base URL",
            ).getOrElse { error ->
                throw ModelRequestException(AgentFailure.INVALID_CONFIGURATION, error)
            }
            val resolvedModel = config.modelIdOverride?.takeIf { it.isNotBlank() } ?: request.modelId
            val payload = buildRequestBody(request, resolvedModel)
            val headers = buildMap {
                config.apiKey.trim().takeIf { it.isNotEmpty() }?.let {
                    put("Authorization", "Bearer $it")
                }
            }
            val url = "$baseUrl/chat/completions"

            session.use(LocalModelSession.Model.Generation, IDLE_TIMEOUT_MS, {}) {
                activeJob = coroutineContext[Job]
                val tools = sortedMapOf<Int, PendingToolCall>()
                val parser = ThinkingStreamParser()
                try {
                    client.stream(
                        ProviderHttpRequest(
                            url = url,
                            headers = headers,
                            body = payload.toString(),
                        ),
                    ).collect { frame ->
                        coroutineContext.ensureActive()
                        val data = frame.data.trim()
                        if (data.isEmpty() || data == "[DONE]") return@collect
                        val root = parseJsonObject(data) ?: return@collect
                        if (root.hasNonNull("error")) {
                            val error = root.optObject("error")
                            throw ModelRequestException(
                                AgentFailure.LOCAL_MODEL_ERROR,
                                IllegalStateException(
                                    error?.optString("message")
                                        ?: error?.optPrimitiveString("code")
                                        ?: "Local inference server returned an error",
                                ),
                            )
                        }
                        val choice = root.optArray("choices")?.firstOrNull() as? JsonObject ?: return@collect
                        val delta = choice.optObject("delta") ?: return@collect
                        val reasoning = (delta.optString("reasoning_content")
                            ?: delta.optString("reasoning")).orEmpty()
                        val content = delta.optString("content").orEmpty()
                        if (reasoning.isNotEmpty()) {
                            emit(LocalInferenceChunk(thought = reasoning))
                        }
                        if (content.isNotEmpty()) {
                            val (visibleText, parsedThought) = parser.feed(content)
                            if (parsedThought.isNotEmpty() || visibleText.isNotEmpty()) {
                                emit(LocalInferenceChunk(text = visibleText, thought = parsedThought))
                            }
                        }
                        delta.optArray("tool_calls")?.forEachIndexed { position, element ->
                            val item = element as? JsonObject ?: return@forEachIndexed
                            val index = if ("index" in item) item.optInt("index") else position
                            val pending = tools.getOrPut(index) { PendingToolCall() }
                            val function = item.optObject("function")
                            function?.optString("name")?.takeIf { it.isNotBlank() }?.let {
                                if (pending.name.isEmpty()) pending.name = it
                            }
                            function?.optString("arguments")?.let { pending.arguments.append(it) }
                        }
                    }
                    val (tailText, tailThought) = parser.flush()
                    val toolCalls = tools.values
                        .filter { it.name.isNotBlank() }
                        .map { pending ->
                            LocalInferenceToolCall(
                                name = pending.name,
                                arguments = parseJsonArguments(pending.arguments.toString().trim().ifEmpty { "{}" }),
                            )
                        }
                    if (tailText.isNotEmpty() || tailThought.isNotEmpty() || toolCalls.isNotEmpty()) {
                        emit(
                            LocalInferenceChunk(
                                text = tailText,
                                thought = tailThought,
                                toolCalls = toolCalls,
                            ),
                        )
                    }
                } finally {
                    activeJob = null
                }
            }
        }.flowOn(Dispatchers.IO)
    }

    private fun buildRequestBody(
        request: LocalInferenceRequest,
        modelId: String,
    ): JsonObject {
        val allMessages = request.history + request.lastMessage
        val messages = buildJsonArray {
            request.systemInstruction?.takeIf { it.isNotBlank() }?.let { system ->
                add(
                    buildJsonObject {
                        put("role", "system")
                        put("content", system)
                    },
                )
            }
            var toolCounter = 0
            val pendingToolCallIds = ArrayDeque<String>()
            for (message in allMessages) {
                when (message.role) {
                    LocalInferenceRole.SYSTEM -> {
                        if (message.text.isNotBlank()) {
                            add(
                                buildJsonObject {
                                    put("role", "system")
                                    put("content", message.text)
                                },
                            )
                        }
                    }
                    LocalInferenceRole.USER -> {
                        add(
                            buildJsonObject {
                                put("role", "user")
                                put("content", message.text)
                            },
                        )
                    }
                    LocalInferenceRole.MODEL -> {
                        add(
                            buildJsonObject {
                                put("role", "assistant")
                                if (message.text.isNotEmpty() || message.toolCalls.isEmpty()) {
                                    put("content", message.text)
                                }
                                if (message.toolCalls.isNotEmpty()) {
                                    put(
                                        "tool_calls",
                                        buildJsonArray {
                                            message.toolCalls.forEach { call ->
                                                val callId = "local_call_${toolCounter++}"
                                                pendingToolCallIds.addLast(callId)
                                                add(
                                                    buildJsonObject {
                                                        put("id", callId)
                                                        put("type", "function")
                                                        put(
                                                            "function",
                                                            buildJsonObject {
                                                                put("name", call.name)
                                                                put("arguments", call.arguments.toJsonElement().toString())
                                                            },
                                                        )
                                                    },
                                                )
                                            }
                                        },
                                    )
                                }
                            },
                        )
                    }
                    LocalInferenceRole.TOOL -> {
                        message.toolResponses.forEach { (name, payload) ->
                            val callId = pendingToolCallIds.removeFirstOrNull() ?: "local_call_${toolCounter++}"
                            add(
                                buildJsonObject {
                                    put("role", "tool")
                                    put("name", name)
                                    put("tool_call_id", callId)
                                    put("content", payload)
                                },
                            )
                        }
                    }
                }
            }
        }

        val parsedTools = request.toolDescriptions.mapNotNull(::parseJsonObject)
        return buildJsonObject {
            put("model", modelId)
            put("messages", messages)
            put("stream", true)
            if (parsedTools.isNotEmpty()) {
                put(
                    "tools",
                    buildJsonArray {
                        parsedTools.forEach { toolObj ->
                            add(
                                buildJsonObject {
                                    put("type", "function")
                                    put("function", toolObj)
                                },
                            )
                        }
                    },
                )
            }
            if (request.effort != ThinkingEffort.OFF && supportsThinking(modelId)) {
                val effort = when (request.effort) {
                    ThinkingEffort.LOW -> "low"
                    ThinkingEffort.MEDIUM -> "medium"
                    ThinkingEffort.HIGH -> "high"
                    ThinkingEffort.OFF -> "none"
                }
                put("reasoning_effort", effort)
            } else {
                put("temperature", 0.0)
            }
        }
    }

    private class PendingToolCall(
        var name: String = "",
        val arguments: StringBuilder = StringBuilder(),
    )

    private companion object {
        const val IDLE_TIMEOUT_MS = 30_000L
    }
}

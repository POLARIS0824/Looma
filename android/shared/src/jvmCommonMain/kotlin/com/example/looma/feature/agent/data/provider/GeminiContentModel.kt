package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.data.parseJsonArguments
import com.example.looma.feature.agent.data.toJsonElement
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.GeminiThinking
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingCapabilities
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FinishReason
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class GeminiContentModel(
    httpClient: HttpClient,
    private val binding: AgentModelBinding,
) : Model {
    private val client = NativeModelClient(httpClient)

    override val name: String get() = binding.modelId

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> = flow {
        val modelId = binding.modelId
        val supportsThinking = ThinkingCapabilities.supportsThinking(
            ProviderProtocol.GEMINI_CONTENT,
            modelId,
        )
        val body = buildRequestBody(request, modelId, supportsThinking)
        val key = binding.connection.apiKey.trim()
        val headers = if (key.isNotEmpty()) mapOf("x-goog-api-key" to key) else emptyMap()
        val url = "${v1BetaBase(binding.connection)}/models/" +
            "${modelId.removePrefix("models/")}:streamGenerateContent?alt=sse"

        val visible = StringBuilder()
        val thinking = StringBuilder()
        var visibleSignature: String? = null
        var thinkingSignature: String? = null
        val calls = mutableListOf<GeminiToolCall>()
        var finishReason: FinishReason? = null

        client.stream(ProviderHttpRequest(url = url, headers = headers, body = body.toString())).collect { frame ->
            val data = frame.data.trim()
            if (data.isEmpty()) return@collect
            val root = parseJsonObject(data) ?: return@collect
            if (root.hasNonNull("error")) {
                val error = root.optObject("error")
                val code = error?.optInt("code", -1) ?: -1
                val status = error?.optString("status")?.uppercase()
                throw ModelRequestException(
                    classifyError(
                        status = status,
                        code = code.takeIf { it >= 0 }?.toString(),
                        type = error?.optString("type"),
                        message = error?.optString("message"),
                    ),
                )
            }
            val blockReason = root.optObject("promptFeedback")?.optString("blockReason")
                ?.takeIf { it.isNotEmpty() }
            if (blockReason != null) throw ModelRequestException(AgentFailure.REQUEST_REJECTED)
            val candidate = root.optArray("candidates")?.firstOrNull() as? JsonObject ?: return@collect
            val rawFinish = candidate.optString("finishReason")?.takeIf { it.isNotEmpty() }
            if (rawFinish != null && rawFinish.uppercase() in ERROR_FINISH_REASONS) {
                throw ModelRequestException(AgentFailure.REQUEST_REJECTED)
            }
            val parts = candidate.optObject("content")?.optArray("parts")
            if (parts != null) {
                for (element in parts) {
                    val part = element as? JsonObject ?: continue
                    val functionCall = part.optObject("functionCall")
                    if (functionCall != null) {
                        val name = (functionCall.optString("name") ?: "").trim()
                        if (name.isNotEmpty()) {
                            calls.add(
                                GeminiToolCall(
                                    id = (functionCall.optString("id") ?: "").trim(),
                                    name = name,
                                    argumentsJson = functionCall.optObject("args")?.toString() ?: "{}",
                                    thoughtSignature = part.optString("thoughtSignature")
                                        ?.takeIf { it.isNotEmpty() },
                                ),
                            )
                        }
                        continue
                    }
                    val piece = part.optString("text") ?: continue
                    val signature = part.optString("thoughtSignature")?.takeIf { it.isNotEmpty() }
                    if (part.optBoolean("thought", false)) {
                        thinking.append(piece)
                        if (signature != null) thinkingSignature = signature
                        if (stream && piece.isNotEmpty()) {
                            emit(partialText(piece, thought = true, signature = signature))
                        }
                    } else {
                        visible.append(piece)
                        if (signature != null) visibleSignature = signature
                        if (stream && piece.isNotEmpty()) {
                            emit(partialText(piece, thought = false, signature = signature))
                        }
                    }
                }
            }
            if (rawFinish != null) finishReason = mapFinishReason(rawFinish, calls.isNotEmpty())
        }

        val finalParts = buildList {
            if (thinking.isNotBlank()) {
                add(
                    Part(
                        text = thinking.toString(),
                        thought = true,
                        thoughtSignature = thinkingSignature?.toByteArray(Charsets.UTF_8),
                    ),
                )
            }
            if (visible.isNotEmpty() || calls.isEmpty()) {
                add(
                    Part(
                        text = visible.toString(),
                        thoughtSignature = visibleSignature?.toByteArray(Charsets.UTF_8),
                    ),
                )
            }
            calls.forEach { call ->
                add(
                    Part(
                        functionCall = FunctionCall(
                            name = call.name,
                            args = parseJsonArguments(call.argumentsJson),
                            id = call.id.ifEmpty { null },
                        ),
                        thoughtSignature = call.thoughtSignature?.toByteArray(Charsets.UTF_8),
                    ),
                )
            }
        }
        emit(
            LlmResponse(
                content = Content(role = Role.MODEL, parts = finalParts),
                finishReason = finishReason,
            ),
        )
    }

    private fun buildRequestBody(
        request: LlmRequest,
        modelId: String,
        supportsThinking: Boolean,
    ): JsonObject {
        val systemParts = buildList {
            request.config.systemInstruction?.parts.orEmpty()
                .mapNotNull { it.text }
                .joinToString("\n\n")
                .takeIf { it.isNotBlank() }
                ?.let(::add)
            request.contents.filter { it.role == Role.SYSTEM }.forEach { content ->
                content.parts.mapNotNull { it.text }
                    .joinToString("\n")
                    .takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
        }
        val contentsList = mutableListOf<JsonObject>()
        val pendingToolParts = mutableListOf<JsonObject>()
        fun flushPendingToolParts() {
            if (pendingToolParts.isEmpty()) return
            val flushed = pendingToolParts.toList()
            pendingToolParts.clear()
            contentsList.add(
                buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray { flushed.forEach { add(it) } })
                },
            )
        }
        request.contents.forEach { content ->
            when (content.role?.lowercase()) {
                "system" -> Unit
                "model", "assistant" -> {
                    flushPendingToolParts()
                    val partList = mutableListOf<JsonObject>()
                    content.parts.forEach { part ->
                        val call = part.functionCall
                        if (call != null) {
                            partList.add(
                                buildJsonObject {
                                    put(
                                        "functionCall",
                                        buildJsonObject {
                                            put("name", call.name)
                                            put("args", call.args.toJsonElement())
                                            call.id?.takeIf { it.isNotBlank() }?.let { put("id", it) }
                                        },
                                    )
                                    part.thoughtSignature?.takeIf { it.isNotEmpty() }?.let {
                                        put("thoughtSignature", it.toString(Charsets.UTF_8))
                                    }
                                },
                            )
                            return@forEach
                        }
                        val text = part.text
                        val signature = part.thoughtSignature?.takeIf { it.isNotEmpty() }
                        if (text.isNullOrEmpty() && signature == null) return@forEach
                        partList.add(
                            buildJsonObject {
                                put("text", text.orEmpty())
                                if (part.thought == true) put("thought", true)
                                signature?.let { put("thoughtSignature", it.toString(Charsets.UTF_8)) }
                            },
                        )
                    }
                    if (partList.isEmpty()) {
                        partList.add(buildJsonObject { put("text", "") })
                    }
                    contentsList.add(
                        buildJsonObject {
                            put("role", "model")
                            put("parts", buildJsonArray { partList.forEach { add(it) } })
                        },
                    )
                }
                else -> {
                    val responses = content.parts.mapNotNull { it.functionResponse }
                    responses.forEach { response ->
                        val map = response.response
                        val payload = if (map["error"] != null) {
                            buildJsonObject { put("error", map.toJsonElement()) }
                        } else {
                            buildJsonObject { put("result", map.toJsonElement()) }
                        }
                        pendingToolParts.add(
                            buildJsonObject {
                                put(
                                    "functionResponse",
                                    buildJsonObject {
                                        put("name", response.name)
                                        put("response", payload)
                                        response.id?.takeIf { it.isNotBlank() }?.let { put("id", it) }
                                    },
                                )
                            },
                        )
                    }
                    val text = content.parts
                        .filter { it.functionResponse == null }
                        .mapNotNull { it.text }
                        .joinToString("")
                    if (text.isNotBlank()) {
                        flushPendingToolParts()
                        contentsList.add(
                            buildJsonObject {
                                put("role", "user")
                                put("parts", buildJsonArray { add(buildJsonObject { put("text", text) }) })
                            },
                        )
                    }
                }
            }
        }
        flushPendingToolParts()

        val generationConfig = buildJsonObject {
            put("temperature", 0.0)
            request.config.maxOutputTokens?.let { put("maxOutputTokens", it) }
            if (supportsThinking) {
                val thinkingConfig = when (
                    val config = ThinkingCapabilities.geminiThinking(modelId, binding.effort)
                ) {
                    is GeminiThinking.Level -> buildJsonObject {
                        put("thinkingLevel", config.level)
                        put("includeThoughts", config.includeThoughts)
                    }
                    is GeminiThinking.Budget -> buildJsonObject {
                        put("thinkingBudget", config.budget)
                        put("includeThoughts", config.includeThoughts)
                    }
                    GeminiThinking.ZeroBudget -> buildJsonObject {
                        put("thinkingBudget", 0)
                        put("includeThoughts", false)
                    }
                }
                put("thinkingConfig", thinkingConfig)
            }
        }

        val declarations = request.tools.values.mapNotNull { it.declaration() }
        return buildJsonObject {
            put("contents", buildJsonArray { contentsList.forEach { add(it) } })
            put("generationConfig", generationConfig)
            if (declarations.isNotEmpty()) {
                put(
                    "tools",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put(
                                    "functionDeclarations",
                                    buildJsonArray {
                                        declarations.forEach { declaration ->
                                            add(
                                                buildJsonObject {
                                                    put("name", declaration.name)
                                                    put("description", declaration.description.orEmpty())
                                                    put("parameters", declaration.toJsonSchemaObject())
                                                },
                                            )
                                        }
                                    },
                                )
                            },
                        )
                    },
                )
            }
            if (systemParts.isNotEmpty()) {
                put(
                    "systemInstruction",
                    buildJsonObject {
                        put(
                            "parts",
                            buildJsonArray {
                                add(buildJsonObject { put("text", systemParts.joinToString("\n\n")) })
                            },
                        )
                    },
                )
            }
        }
    }

    private fun partialText(chunk: String, thought: Boolean, signature: String? = null): LlmResponse = LlmResponse(
        content = Content(
            role = Role.MODEL,
            parts = listOf(
                Part(
                    text = chunk,
                    thought = thought.takeIf { it },
                    thoughtSignature = signature?.toByteArray(Charsets.UTF_8),
                ),
            ),
        ),
        partial = true,
    )

    private fun mapFinishReason(raw: String, hasToolCalls: Boolean): FinishReason = when (raw.uppercase()) {
        "STOP" -> FinishReason.STOP
        "MAX_TOKENS" -> FinishReason.MAX_TOKENS
        "MALFORMED_FUNCTION_CALL" -> FinishReason.MALFORMED_FUNCTION_CALL
        "SAFETY", "IMAGE_SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII" -> FinishReason.SAFETY
        else -> if (hasToolCalls) FinishReason.STOP else FinishReason.OTHER
    }

    private fun v1BetaBase(connection: ProviderConnection): String {
        val base = connection.effectiveBaseUrl()
        return if (base.endsWith("/v1beta")) base else "$base/v1beta"
    }

    private class GeminiToolCall(
        val id: String,
        val name: String,
        val argumentsJson: String,
        val thoughtSignature: String?,
    )

    private companion object {
        val ERROR_FINISH_REASONS = setOf(
            "MALFORMED_FUNCTION_CALL",
            "SAFETY",
            "IMAGE_SAFETY",
            "RECITATION",
            "BLOCKLIST",
            "PROHIBITED_CONTENT",
            "SPII",
            "UNEXPECTED_TOOL_CALL",
        )
    }
}

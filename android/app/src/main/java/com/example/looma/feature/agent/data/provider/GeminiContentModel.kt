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
import org.json.JSONArray
import org.json.JSONObject

internal class GeminiContentModel(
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
            if (root.has("error") && !root.isNull("error")) {
                val error = root.optJSONObject("error")
                val code = error?.optInt("code", -1) ?: -1
                val status = (error?.opt("status") as? String)?.uppercase()
                throw ModelRequestException(
                    classifyError(
                        status = status,
                        code = code.takeIf { it >= 0 }?.toString(),
                        type = error?.opt("type") as? String,
                        message = error?.opt("message") as? String,
                    ),
                )
            }
            val blockReason = (root.optJSONObject("promptFeedback")?.opt("blockReason") as? String)
                ?.takeIf { it.isNotEmpty() }
            if (blockReason != null) throw ModelRequestException(AgentFailure.REQUEST_REJECTED)
            val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: return@collect
            val rawFinish = (candidate.opt("finishReason") as? String)?.takeIf { it.isNotEmpty() }
            if (rawFinish != null && rawFinish.uppercase() in ERROR_FINISH_REASONS) {
                throw ModelRequestException(AgentFailure.REQUEST_REJECTED)
            }
            val parts = candidate.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) {
                for (index in 0 until parts.length()) {
                    val part = parts.optJSONObject(index) ?: continue
                    val functionCall = part.optJSONObject("functionCall")
                    if (functionCall != null) {
                        val name = ((functionCall.opt("name") as? String) ?: "").trim()
                        if (name.isNotEmpty()) {
                            calls.add(
                                GeminiToolCall(
                                    id = ((functionCall.opt("id") as? String) ?: "").trim(),
                                    name = name,
                                    argumentsJson = functionCall.optJSONObject("args")?.toString() ?: "{}",
                                    thoughtSignature = (part.opt("thoughtSignature") as? String)
                                        ?.takeIf { it.isNotEmpty() },
                                ),
                            )
                        }
                        continue
                    }
                    val piece = part.opt("text") as? String ?: continue
                    val signature = (part.opt("thoughtSignature") as? String)
                        ?.takeIf { it.isNotEmpty() }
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
    ): JSONObject {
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
        val contents = JSONArray()
        val pendingToolParts = mutableListOf<JSONObject>()
        fun flushPendingToolParts() {
            if (pendingToolParts.isEmpty()) return
            val parts = JSONArray()
            pendingToolParts.forEach { parts.put(it) }
            pendingToolParts.clear()
            contents.put(JSONObject().put("role", "user").put("parts", parts))
        }
        request.contents.forEach { content ->
            when (content.role?.lowercase()) {
                "system" -> Unit
                "model", "assistant" -> {
                    flushPendingToolParts()
                    val parts = JSONArray()
                    content.parts.forEach { part ->
                        val call = part.functionCall
                        if (call != null) {
                            val functionCall = JSONObject()
                                .put("name", call.name)
                                .put("args", JSONObject(call.args.toJsonElement().toString()))
                            call.id?.takeIf { it.isNotBlank() }?.let { functionCall.put("id", it) }
                            val jsonPart = JSONObject().put("functionCall", functionCall)
                            part.thoughtSignature?.takeIf { it.isNotEmpty() }?.let {
                                jsonPart.put("thoughtSignature", it.toString(Charsets.UTF_8))
                            }
                            parts.put(jsonPart)
                            return@forEach
                        }
                        val text = part.text
                        val signature = part.thoughtSignature?.takeIf { it.isNotEmpty() }
                        if (text.isNullOrEmpty() && signature == null) return@forEach
                        val jsonPart = JSONObject().put("text", text.orEmpty())
                        if (part.thought == true) jsonPart.put("thought", true)
                        signature?.let { jsonPart.put("thoughtSignature", it.toString(Charsets.UTF_8)) }
                        parts.put(jsonPart)
                    }
                    if (parts.length() == 0) {
                        parts.put(JSONObject().put("text", ""))
                    }
                    contents.put(JSONObject().put("role", "model").put("parts", parts))
                }
                else -> {
                    val responses = content.parts.mapNotNull { it.functionResponse }
                    responses.forEach { response ->
                        val map = response.response
                        val payload = if (map["error"] != null) {
                            JSONObject().put("error", JSONObject(map.toJsonElement().toString()))
                        } else {
                            JSONObject().put("result", JSONObject(map.toJsonElement().toString()))
                        }
                        val functionResponse = JSONObject()
                            .put("name", response.name)
                            .put("response", payload)
                        response.id?.takeIf { it.isNotBlank() }?.let { functionResponse.put("id", it) }
                        pendingToolParts.add(JSONObject().put("functionResponse", functionResponse))
                    }
                    val text = content.parts
                        .filter { it.functionResponse == null }
                        .mapNotNull { it.text }
                        .joinToString("")
                    if (text.isNotBlank()) {
                        flushPendingToolParts()
                        contents.put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", text))),
                        )
                    }
                }
            }
        }
        flushPendingToolParts()

        val generationConfig = JSONObject().put("temperature", 0.0)
        request.config.maxOutputTokens?.let { generationConfig.put("maxOutputTokens", it) }
        if (supportsThinking) {
            val thinkingConfig = when (
                val thinkingConfig = ThinkingCapabilities.geminiThinking(modelId, binding.effort)
            ) {
                is GeminiThinking.Level -> JSONObject()
                    .put("thinkingLevel", thinkingConfig.level)
                    .put("includeThoughts", thinkingConfig.includeThoughts)
                is GeminiThinking.Budget -> JSONObject()
                    .put("thinkingBudget", thinkingConfig.budget)
                    .put("includeThoughts", thinkingConfig.includeThoughts)
                GeminiThinking.ZeroBudget -> JSONObject()
                    .put("thinkingBudget", 0)
                    .put("includeThoughts", false)
            }
            generationConfig.put("thinkingConfig", thinkingConfig)
        }

        val body = JSONObject()
            .put("contents", contents)
            .put("generationConfig", generationConfig)
        val declarations = request.tools.values.mapNotNull { it.declaration() }
        if (declarations.isNotEmpty()) {
            val functions = JSONArray()
            declarations.forEach { declaration ->
                functions.put(
                    JSONObject()
                        .put("name", declaration.name)
                        .put("description", declaration.description.orEmpty())
                        .put("parameters", declaration.toJsonSchemaObject()),
                )
            }
            body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", functions)))
        }
        if (systemParts.isNotEmpty()) {
            body.put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemParts.joinToString("\n\n"))),
                ),
            )
        }
        return body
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

package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.data.parseJsonArguments
import com.example.looma.feature.agent.data.toJsonElement
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingCapabilities
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FinishReason
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import io.ktor.client.HttpClient
import java.net.URI
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class OpenAiChatModel(
    httpClient: HttpClient,
    private val binding: AgentModelBinding,
) : Model {
    private val client = NativeModelClient(httpClient)

    override val name: String get() = binding.modelId

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> = flow {
        val modelId = binding.modelId
        val supportsThinking = ThinkingCapabilities.supportsThinking(
            ProviderProtocol.OPENAI_CHAT,
            modelId,
        )
        val body = buildRequestBody(request, modelId, supportsThinking)
        val headers = buildMap {
            binding.connection.apiKey.trim().takeIf { it.isNotEmpty() }?.let {
                put("Authorization", "Bearer $it")
            }
            if (binding.connection.preset == ProviderPreset.OPENROUTER) {
                put("X-OpenRouter-Title", "Looma")
            }
            if (isOpenCode(binding.connection)) {
                put("x-opencode-session", "looma-${binding.sessionId}")
            }
        }
        val text = StringBuilder()
        val thinking = StringBuilder()
        val tools = sortedMapOf<Int, ToolCallBlock>()
        var finishReason: FinishReason? = null

        client.stream(
            ProviderHttpRequest(
                url = "${binding.connection.effectiveBaseUrl()}/chat/completions",
                headers = headers,
                body = body.toString(),
            ),
        ).collect { frame ->
            val data = frame.data.trim()
            if (data.isEmpty() || data == "[DONE]") return@collect
            val root = parseJsonObject(data) ?: return@collect
            if (root.hasNonNull("error")) {
                val error = root.optObject("error")
                throw ModelRequestException(
                    classifyError(
                        status = error?.optString("status"),
                        code = error?.optPrimitiveString("code"),
                        type = error?.optString("type"),
                        message = error?.optString("message"),
                    ),
                )
            }
            val choice = root.optArray("choices")?.firstOrNull() as? JsonObject ?: return@collect
            val delta = choice.optObject("delta")
            val reasoning = (delta?.optString("reasoning_content")
                ?: delta?.optString("reasoning")).orEmpty()
            if (reasoning.isNotEmpty()) {
                thinking.append(reasoning)
                if (stream) emit(partialText(reasoning, thought = true))
            }
            val chunk = delta?.optString("content").orEmpty()
            if (chunk.isNotEmpty()) {
                text.append(chunk)
                if (stream) emit(partialText(chunk, thought = false))
            }
            delta?.optArray("tool_calls")?.forEachIndexed { position, element ->
                val item = element as? JsonObject ?: return@forEachIndexed
                val index = if ("index" in item) item.optInt("index") else position
                val block = tools.getOrPut(index) { ToolCallBlock() }
                item.optString("id")?.takeIf { it.isNotBlank() }?.let { block.id = it }
                val function = item.optObject("function")
                function?.optString("name")?.takeIf { it.isNotBlank() }?.let {
                    if (block.name.isEmpty()) block.name = it
                }
                function?.optString("arguments")?.let { block.arguments.append(it) }
            }
            val finish = choice.optString("finish_reason")?.takeIf { it.isNotEmpty() }
            if (finish != null) finishReason = mapFinishReason(finish)
        }

        val parts = buildList {
            if (thinking.isNotEmpty()) {
                add(Part(text = thinking.toString(), thought = true))
            }
            if (text.isNotEmpty() || tools.isEmpty()) {
                add(Part(text = text.toString()))
            }
            tools.values.forEach { tool ->
                add(
                    Part(
                        functionCall = FunctionCall(
                            name = tool.name,
                            args = parseJsonArguments(tool.arguments.toString().trim().ifEmpty { "{}" }),
                            id = tool.id.ifEmpty { null },
                        ),
                    ),
                )
            }
        }
        emit(
            LlmResponse(
                content = Content(role = Role.MODEL, parts = parts),
                finishReason = finishReason ?: if (tools.isNotEmpty()) FinishReason.STOP else null,
            ),
        )
    }

    private fun buildRequestBody(
        request: LlmRequest,
        modelId: String,
        supportsThinking: Boolean,
    ): JsonObject {
        val messages = buildJsonArray {
            request.config.systemInstruction?.parts.orEmpty()
                .mapNotNull { it.text }
                .joinToString("\n\n")
                .takeIf { it.isNotBlank() }
                ?.let {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put("content", it)
                        },
                    )
                }
            request.contents.filter { it.role == Role.SYSTEM }.forEach { content ->
                content.parts.mapNotNull { it.text }
                    .joinToString("\n")
                    .takeIf { it.isNotBlank() }
                    ?.let {
                        add(
                            buildJsonObject {
                                put("role", "system")
                                put("content", it)
                            },
                        )
                    }
            }
            request.contents.forEach { content ->
                when (content.role?.lowercase()) {
                    "system" -> Unit
                    "model", "assistant" -> {
                        val parts = content.parts
                        val calls = parts.mapNotNull { it.functionCall }
                        val visible = parts
                            .filter { it.thought != true && it.functionCall == null }
                            .mapNotNull { it.text }
                            .joinToString("")
                        add(
                            buildJsonObject {
                                put("role", "assistant")
                                if (visible.isNotEmpty() || calls.isEmpty()) put("content", visible)
                                if (calls.isNotEmpty()) {
                                    put(
                                        "tool_calls",
                                        buildJsonArray {
                                            calls.forEachIndexed { index, call ->
                                                add(
                                                    buildJsonObject {
                                                        put("id", call.id?.takeIf { it.isNotBlank() } ?: "call_$index")
                                                        put("type", "function")
                                                        put(
                                                            "function",
                                                            buildJsonObject {
                                                                put("name", call.name)
                                                                put("arguments", call.args.toJsonElement().toString())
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
                    else -> {
                        val userText = StringBuilder()
                        content.parts.forEach { part ->
                            val response = part.functionResponse
                            if (response != null) {
                                add(
                                    buildJsonObject {
                                        put("role", "tool")
                                        put("tool_call_id", response.id.orEmpty())
                                        put("content", response.response.toJsonElement().toString())
                                    },
                                )
                            } else {
                                part.text?.let { userText.append(it) }
                            }
                        }
                        if (userText.isNotEmpty()) {
                            add(
                                buildJsonObject {
                                    put("role", "user")
                                    put("content", userText.toString())
                                },
                            )
                        }
                    }
                }
            }
        }

        val declarations = request.tools.values.mapNotNull { it.declaration() }
        return buildJsonObject {
            put("model", modelId)
            put("messages", messages)
            put("stream", true)
            if (declarations.isNotEmpty()) {
                put(
                    "tools",
                    buildJsonArray {
                        declarations.forEach { declaration ->
                            add(
                                buildJsonObject {
                                    put("type", "function")
                                    put(
                                        "function",
                                        buildJsonObject {
                                            put("name", declaration.name)
                                            put("description", declaration.description.orEmpty())
                                            put("parameters", declaration.toJsonSchemaObject())
                                        },
                                    )
                                },
                            )
                        }
                    },
                )
            }
            request.config.maxOutputTokens?.let { put("max_tokens", it) }
            if (supportsThinking) {
                val effort = when (binding.effort) {
                    ThinkingEffort.OFF -> ThinkingCapabilities.openAiOffReasoningEffort(modelId)
                    ThinkingEffort.LOW -> "low"
                    ThinkingEffort.MEDIUM -> "medium"
                    ThinkingEffort.HIGH -> "high"
                }
                put("reasoning_effort", effort)
            } else {
                put("temperature", 0.0)
            }
        }
    }

    private fun partialText(chunk: String, thought: Boolean): LlmResponse = LlmResponse(
        content = Content(
            role = Role.MODEL,
            parts = listOf(Part(text = chunk, thought = thought.takeIf { it })),
        ),
        partial = true,
    )

    private fun mapFinishReason(reason: String): FinishReason = when (reason.lowercase()) {
        "stop", "tool_calls", "function_call" -> FinishReason.STOP
        "length" -> FinishReason.MAX_TOKENS
        "content_filter" -> FinishReason.SAFETY
        else -> FinishReason.OTHER
    }

    private fun isOpenCode(connection: ProviderConnection): Boolean {
        if (connection.preset == ProviderPreset.OPENCODE_GO) return true
        val host = runCatching { URI(connection.effectiveBaseUrl()).host }.getOrNull()?.lowercase().orEmpty()
        return host == OPEN_CODE_HOST || host.endsWith(".$OPEN_CODE_HOST")
    }

    private class ToolCallBlock(
        var id: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder(),
    )

    private companion object {
        const val OPEN_CODE_HOST = "opencode.ai"
    }
}

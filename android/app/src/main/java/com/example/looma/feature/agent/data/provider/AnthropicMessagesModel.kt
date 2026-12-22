package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.data.parseJsonArguments
import com.example.looma.feature.agent.data.toJsonElement
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject

internal class AnthropicMessagesModel(
    httpClient: HttpClient,
    private val binding: AgentModelBinding,
) : Model {
    private val client = NativeModelClient(httpClient)

    override val name: String get() = binding.modelId

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> = flow {
        val modelId = binding.modelId
        val supportsThinking = ThinkingCapabilities.supportsThinking(
            ProviderProtocol.ANTHROPIC_MESSAGES,
            modelId,
        )
        val includeReasoning = supportsThinking && binding.effort != ThinkingEffort.OFF
        val body = buildRequestBody(request, modelId, supportsThinking, includeReasoning)
        val headers = buildMap {
            put("anthropic-version", ANTHROPIC_VERSION)
            binding.connection.apiKey.trim().takeIf { it.isNotEmpty() }?.let { put("x-api-key", it) }
        }
        val text = StringBuilder()
        val thoughts = sortedMapOf<Int, ThoughtBlock>()
        val tools = sortedMapOf<Int, ToolBlock>()
        var finishReason: FinishReason? = null

        client.stream(
            ProviderHttpRequest(
                url = "${v1Base(binding.connection)}/messages",
                headers = headers,
                body = body.toString(),
            ),
        ).collect { frame ->
            val data = frame.data.trim()
            if (data.isEmpty()) return@collect
            val root = parseJsonObject(data) ?: return@collect
            val type = (root.opt("type") as? String)?.takeIf { it.isNotEmpty() } ?: frame.eventType
            if (frame.eventType == "message_stop" || type == "message_stop") return@collect
            if (frame.eventType == "error" || type == "error") {
                val errType = ((root.optJSONObject("error")?.opt("type") as? String) ?: "").lowercase()
                throw ModelRequestException(
                    if (errType == "rate_limit_error" || errType == "overloaded_error") {
                        AgentFailure.RATE_LIMITED
                    } else {
                        AgentFailure.REQUEST_REJECTED
                    },
                )
            }
            when (type) {
                "content_block_start" -> {
                    val block = root.optJSONObject("content_block") ?: return@collect
                    val index = root.optInt("index", 0)
                    when (block.opt("type") as? String) {
                        "thinking" -> thoughts[index] = ThoughtBlock(
                            text = (block.opt("thinking") as? String).orEmpty(),
                            signature = (block.opt("signature") as? String)?.takeIf { it.isNotEmpty() },
                        )
                        "redacted_thinking" -> thoughts[index] = ThoughtBlock(
                            redacted = (block.opt("data") as? String).orEmpty(),
                        )
                        "tool_use" -> {
                            val name = ((block.opt("name") as? String) ?: "").trim()
                            if (name.isNotEmpty()) {
                                tools[index] = ToolBlock(
                                    id = ((block.opt("id") as? String) ?: "").trim(),
                                    name = name,
                                )
                            }
                        }
                    }
                }
                "content_block_delta" -> {
                    val delta = root.optJSONObject("delta") ?: return@collect
                    val index = root.optInt("index", 0)
                    when (delta.opt("type") as? String) {
                        "text_delta" -> {
                            val chunk = (delta.opt("text") as? String).orEmpty()
                            if (chunk.isNotEmpty()) {
                                text.append(chunk)
                                if (stream) emit(partialText(chunk, thought = false))
                            }
                        }
                        "thinking_delta" -> {
                            val chunk = (delta.opt("thinking") as? String).orEmpty()
                            if (chunk.isNotEmpty()) {
                                thoughts.getOrPut(index) { ThoughtBlock() }.text.append(chunk)
                                if (stream) emit(partialText(chunk, thought = true))
                            }
                        }
                        "signature_delta" -> {
                            val signature = (delta.opt("signature") as? String).orEmpty()
                            if (signature.isNotEmpty()) {
                                val block = thoughts.getOrPut(index) { ThoughtBlock() }
                                block.signature = (block.signature ?: "") + signature
                            }
                        }
                        "input_json_delta" -> {
                            val partial = (delta.opt("partial_json") as? String).orEmpty()
                            if (partial.isNotEmpty()) tools[index]?.arguments?.append(partial)
                        }
                    }
                }
                "message_delta" -> {
                    val stopReason = (root.optJSONObject("delta")?.opt("stop_reason") as? String)
                        ?.takeIf { it.isNotEmpty() }
                    if (stopReason != null) finishReason = mapStopReason(stopReason)
                }
            }
        }

        val parts = buildList {
            thoughts.values.forEach { block ->
                when {
                    block.redacted != null -> add(
                        Part(
                            text = block.redacted,
                            thought = true,
                            partMetadata = mapOf("redactedData" to block.redacted),
                        ),
                    )
                    block.text.isNotEmpty() || block.signature != null -> add(
                        Part(
                            text = block.text.toString(),
                            thought = true,
                            thoughtSignature = block.signature
                                ?.takeIf { it.isNotEmpty() }
                                ?.toByteArray(Charsets.UTF_8),
                        ),
                    )
                }
            }
            if (text.isNotEmpty() || tools.isEmpty()) add(Part(text = text.toString()))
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
        includeReasoning: Boolean,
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
        val merged = mutableListOf<Pair<String, MutableList<JSONObject>>>()
        fun appendBlocks(role: String, blocks: List<JSONObject>) {
            if (blocks.isEmpty()) return
            val last = merged.lastOrNull()
            if (last != null && last.first == role) {
                last.second.addAll(blocks)
            } else {
                merged.add(role to blocks.toMutableList())
            }
        }
        request.contents.forEach { content ->
            when (content.role?.lowercase()) {
                "system" -> Unit
                "model", "assistant" -> {
                    val parts = content.parts
                    val reasoning = parts.filter { it.thought == true }
                    val calls = parts.mapNotNull { it.functionCall }
                    val visible = parts
                        .filter { it.thought != true && it.functionCall == null }
                        .mapNotNull { it.text }
                        .joinToString("")
                    val blocks = buildList {
                        if (includeReasoning) {
                            reasoning.forEach { part ->
                                val redacted = part.partMetadata?.get("redactedData") as? String
                                if (redacted != null) {
                                    add(JSONObject().put("type", "redacted_thinking").put("data", redacted))
                                } else {
                                    add(
                                        JSONObject()
                                            .put("type", "thinking")
                                            .put("thinking", part.text.orEmpty())
                                            .put(
                                                "signature",
                                                part.thoughtSignature?.toString(Charsets.UTF_8).orEmpty(),
                                            ),
                                    )
                                }
                            }
                        }
                        if (visible.isNotEmpty() || calls.isEmpty()) {
                            add(JSONObject().put("type", "text").put("text", visible))
                        }
                        calls.forEachIndexed { index, call ->
                            add(
                                JSONObject()
                                    .put("type", "tool_use")
                                    .put("id", call.id?.takeIf { it.isNotBlank() } ?: "toolu_$index")
                                    .put("name", call.name)
                                    .put("input", JSONObject(call.args.toJsonElement().toString())),
                            )
                        }
                    }
                    appendBlocks("assistant", blocks)
                }
                else -> {
                    val blocks = buildList {
                        content.parts.forEach { part ->
                            val response = part.functionResponse
                            if (response != null) {
                                val isError = response.response["error"] != null
                                val block = JSONObject()
                                    .put("type", "tool_result")
                                    .put("tool_use_id", response.id.orEmpty())
                                    .put("content", response.response.toJsonElement().toString())
                                if (isError) block.put("is_error", true)
                                add(block)
                            } else {
                                val piece = part.text
                                if (piece != null) add(JSONObject().put("type", "text").put("text", piece))
                            }
                        }
                    }
                    appendBlocks("user", blocks)
                }
            }
        }

        val jsonMessages = JSONArray()
        merged.forEach { (role, blocks) ->
            val contentArray = JSONArray()
            blocks.forEach { contentArray.put(it) }
            jsonMessages.put(JSONObject().put("role", role).put("content", contentArray))
        }
        val body = JSONObject()
            .put("model", modelId)
            .put("messages", jsonMessages)
        val declarations = request.tools.values.mapNotNull { it.declaration() }
        if (declarations.isNotEmpty()) {
            val toolsArray = JSONArray()
            declarations.forEach { declaration ->
                toolsArray.put(
                    JSONObject()
                        .put("name", declaration.name)
                        .put("description", declaration.description.orEmpty())
                        .put("input_schema", declaration.toJsonSchemaObject()),
                )
            }
            body.put("tools", toolsArray)
        }
        val maxTokens = request.config.maxOutputTokens
        if (supportsThinking && binding.effort != ThinkingEffort.OFF) {
            val budget = when (binding.effort) {
                ThinkingEffort.LOW -> 1024
                ThinkingEffort.MEDIUM -> 4096
                ThinkingEffort.HIGH -> 8192
                ThinkingEffort.OFF -> 0
            }
            body.put("max_tokens", maxOf(maxTokens ?: DEFAULT_MAX_TOKENS, budget + 2048))
            body.put(
                "thinking",
                JSONObject().put("type", "enabled").put("budget_tokens", budget),
            )
        } else {
            body.put("max_tokens", maxTokens ?: DEFAULT_MAX_TOKENS)
            body.put("temperature", 0.0)
            if (supportsThinking && binding.effort == ThinkingEffort.OFF) {
                body.put("thinking", JSONObject().put("type", "disabled"))
            }
        }
        body.put("stream", true)
        if (systemParts.isNotEmpty()) body.put("system", systemParts.joinToString("\n\n"))
        return body
    }

    private fun partialText(chunk: String, thought: Boolean): LlmResponse = LlmResponse(
        content = Content(
            role = Role.MODEL,
            parts = listOf(Part(text = chunk, thought = thought.takeIf { it })),
        ),
        partial = true,
    )

    private fun mapStopReason(reason: String): FinishReason = when (reason.lowercase()) {
        "end_turn", "stop_sequence", "tool_use" -> FinishReason.STOP
        "max_tokens" -> FinishReason.MAX_TOKENS
        else -> FinishReason.OTHER
    }

    private fun v1Base(connection: ProviderConnection): String {
        val base = connection.effectiveBaseUrl()
        return if (base.endsWith("/v1")) base else "$base/v1"
    }

    private class ThoughtBlock(
        text: String = "",
        var signature: String? = null,
        val redacted: String? = null,
    ) {
        val text = StringBuilder(text)
    }

    private class ToolBlock(
        val id: String,
        val name: String,
        val arguments: StringBuilder = StringBuilder(),
    )

    private companion object {
        const val ANTHROPIC_VERSION = "2023-06-01"
        const val DEFAULT_MAX_TOKENS = 8192
    }
}

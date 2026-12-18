package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.GeminiThinking
import com.example.looma.feature.agent.domain.LlmFinishReason
import com.example.looma.feature.agent.domain.LlmMessage
import com.example.looma.feature.agent.domain.LlmRole
import com.example.looma.feature.agent.domain.LlmToolCall
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingCapabilities
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.agent.domain.ToolSpec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class ApiHttpRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

internal data class ApiToolCallDelta(
    val index: Int = 0,
    val id: String? = null,
    val name: String? = null,
    val argumentsDelta: String? = null,
)

internal data class ApiReasoningDelta(
    val index: Int = 0,
    val text: String? = null,
    val signature: String? = null,
    val redactedData: String? = null,
)

internal sealed interface ApiStreamEvent {
    data class Delta(
        val text: String = "",
        val thinking: String = "",
        val toolCalls: List<LlmToolCall> = emptyList(),
        val toolCallDeltas: List<ApiToolCallDelta> = emptyList(),
        val finishReason: LlmFinishReason? = null,
        val reasoningDeltas: List<ApiReasoningDelta> = emptyList(),
    ) : ApiStreamEvent

    data class Done(val finishReason: LlmFinishReason? = null) : ApiStreamEvent

    data class Error(val failure: AgentFailure) : ApiStreamEvent

    data object Ignore : ApiStreamEvent
}

internal interface ModelProtocol {
    fun buildListModelsRequest(connection: ProviderConnection): ApiHttpRequest

    fun parseModelIds(body: String): List<String>

    fun buildStreamRequest(
        connection: ProviderConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String? = null,
        tools: List<ToolSpec> = emptyList(),
        maxOutputTokens: Int? = null,
        thinkingEffort: ThinkingEffort? = null,
    ): ApiHttpRequest

    fun parseStreamEvent(eventType: String?, data: String): ApiStreamEvent
}

internal fun ProviderProtocol.protocol(): ModelProtocol = when (this) {
    ProviderProtocol.OPENAI_CHAT -> OpenAiChatProtocol
    ProviderProtocol.ANTHROPIC_MESSAGES -> AnthropicMessagesProtocol
    ProviderProtocol.GEMINI_CONTENT -> GeminiContentProtocol
}

internal object OpenAiChatProtocol : ModelProtocol {
    override fun buildListModelsRequest(connection: ProviderConnection): ApiHttpRequest = ApiHttpRequest(
        url = "${normalizedBase(connection)}/models",
        headers = authHeaders(connection),
    )

    override fun parseModelIds(body: String): List<String> = parseDataModelIds(body)

    override fun buildStreamRequest(
        connection: ProviderConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildChatRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        thinkingEffort = thinkingEffort,
    )

    private fun buildChatRequest(
        connection: ProviderConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest {
        val jsonMessages = JSONArray()
        systemInstruction?.takeIf { it.isNotBlank() }?.let {
            jsonMessages.put(JSONObject().put("role", "system").put("content", it))
        }
        messages.forEach { message ->
            when (message.role) {
                LlmRole.SYSTEM -> {
                    jsonMessages.put(JSONObject().put("role", "system").put("content", message.content))
                }
                LlmRole.USER -> {
                    jsonMessages.put(JSONObject().put("role", "user").put("content", message.content))
                }
                LlmRole.MODEL -> {
                    val obj = JSONObject().put("role", "assistant")
                    if (message.content.isNotEmpty() || message.toolCalls.isEmpty()) {
                        obj.put("content", message.content)
                    }
                    if (message.toolCalls.isNotEmpty()) {
                        val toolCallsArray = JSONArray()
                        message.toolCalls.forEachIndexed { index, tc ->
                            toolCallsArray.put(
                                JSONObject()
                                    .put("id", tc.id.ifBlank { "call_$index" })
                                    .put("type", "function")
                                    .put(
                                        "function",
                                        JSONObject()
                                            .put("name", tc.name)
                                            .put("arguments", tc.argumentsJson.ifBlank { "{}" }),
                                    ),
                            )
                        }
                        obj.put("tool_calls", toolCallsArray)
                    }
                    jsonMessages.put(obj)
                }
                LlmRole.TOOL -> {
                    val obj = JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", message.toolCallId.orEmpty())
                        .put("content", message.content)
                    message.toolName?.takeIf { it.isNotBlank() }?.let { obj.put("name", it) }
                    jsonMessages.put(obj)
                }
            }
        }
        val body = JSONObject()
            .put("model", modelId)
            .put("messages", jsonMessages)
        if (tools.isNotEmpty()) {
            val toolsArray = JSONArray()
            tools.forEach { spec ->
                toolsArray.put(
                    JSONObject()
                        .put("type", "function")
                        .put(
                            "function",
                            JSONObject()
                                .put("name", spec.name)
                                .put("description", spec.description)
                                .put("parameters", parseSchemaObject(spec.parametersSchemaJson)),
                        ),
                )
            }
            body.put("tools", toolsArray)
        }
        body.put("stream", true)
        maxOutputTokens?.let { body.put("max_tokens", it) }
        val supportsThinking = ThinkingCapabilities.supportsThinking(connection.protocol, modelId)
        if (supportsThinking && thinkingEffort != null && thinkingEffort != ThinkingEffort.OFF) {
            body.put(
                "reasoning_effort",
                when (thinkingEffort) {
                    ThinkingEffort.LOW -> "low"
                    ThinkingEffort.MEDIUM -> "medium"
                    ThinkingEffort.HIGH -> "high"
                    ThinkingEffort.OFF -> "none"
                },
            )
        } else if (supportsThinking && thinkingEffort == ThinkingEffort.OFF) {
            body.put("reasoning_effort", ThinkingCapabilities.openAiOffReasoningEffort(modelId))
        } else {
            body.put("temperature", 0.0)
        }
        return ApiHttpRequest(
            url = "${normalizedBase(connection)}/chat/completions",
            headers = authHeaders(connection),
            body = body.toString(),
        )
    }

    override fun parseStreamEvent(eventType: String?, data: String): ApiStreamEvent {
        val trimmed = data.trim()
        if (trimmed.isEmpty()) return ApiStreamEvent.Ignore
        if (trimmed == "[DONE]") return ApiStreamEvent.Done()
        val root = parseJsonObject(trimmed) ?: return ApiStreamEvent.Ignore
        if (root.has("error") && !root.isNull("error")) {
            val errObj = root.optJSONObject("error")
            val failure = if (errObj != null) {
                val code = errObj.opt("code")?.toString()?.lowercase()
                val type = errObj.optString("type").lowercase()
                if (
                    code == "429" ||
                    code == "rate_limit_exceeded" ||
                    type == "rate_limit_error" ||
                    type == "insufficient_quota"
                ) {
                    AgentFailure.RATE_LIMITED
                } else {
                    AgentFailure.REQUEST_REJECTED
                }
            } else {
                AgentFailure.REQUEST_REJECTED
            }
            return ApiStreamEvent.Error(failure)
        }
        val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return ApiStreamEvent.Ignore
        val delta = choice.optJSONObject("delta")
        val text = (delta?.opt("content") as? String).orEmpty()
        val thinking = ((delta?.opt("reasoning_content") as? String)
            ?: (delta?.opt("reasoning") as? String)).orEmpty()
        val toolCallDeltas = parseOpenAiToolCallDeltas(delta?.optJSONArray("tool_calls"))
        val finishReason = choice.optString("finish_reason")
            .takeIf { it.isNotEmpty() }
            ?.let { mapOpenAiFinishReason(it, toolCallDeltas.isNotEmpty()) }
        return if (text.isEmpty() && thinking.isEmpty() && toolCallDeltas.isEmpty() && finishReason == null) {
            ApiStreamEvent.Ignore
        } else {
            ApiStreamEvent.Delta(
                text = text,
                thinking = thinking,
                toolCallDeltas = toolCallDeltas,
                finishReason = finishReason,
            )
        }
    }

    private fun parseOpenAiToolCallDeltas(array: JSONArray?): List<ApiToolCallDelta> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val index = obj.optInt("index", i)
                val id = (obj.opt("id") as? String)?.takeIf { it.isNotEmpty() }
                val fn = obj.optJSONObject("function")
                val name = (fn?.opt("name") as? String)?.takeIf { it.isNotEmpty() }
                val argsDelta = fn?.opt("arguments") as? String
                add(ApiToolCallDelta(index = index, id = id, name = name, argumentsDelta = argsDelta))
            }
        }
    }

    private fun mapOpenAiFinishReason(reason: String, hasToolCalls: Boolean): LlmFinishReason =
        when (reason.lowercase()) {
            "stop" -> if (hasToolCalls) LlmFinishReason.TOOL_CALLS else LlmFinishReason.STOP
            "tool_calls", "function_call" -> LlmFinishReason.TOOL_CALLS
            "length" -> LlmFinishReason.MAX_TOKENS
            "content_filter" -> LlmFinishReason.SAFETY
            else -> if (hasToolCalls) LlmFinishReason.TOOL_CALLS else LlmFinishReason.OTHER
        }

    private fun authHeaders(connection: ProviderConnection): Map<String, String> =
        connection.apiKey.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { mapOf("Authorization" to "Bearer $it") }
            ?: emptyMap()
}

internal object AnthropicMessagesProtocol : ModelProtocol {
    private const val ANTHROPIC_VERSION = "2023-06-01"
    private const val DEFAULT_MAX_TOKENS = 8192

    override fun buildListModelsRequest(connection: ProviderConnection): ApiHttpRequest = ApiHttpRequest(
        url = "${v1Base(connection)}/models",
        headers = authHeaders(connection),
    )

    override fun parseModelIds(body: String): List<String> = parseDataModelIds(body)

    override fun buildStreamRequest(
        connection: ProviderConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildMessagesRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        thinkingEffort = thinkingEffort,
    )

    private fun buildMessagesRequest(
        connection: ProviderConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest {
        val systemParts = buildList {
            systemInstruction?.takeIf { it.isNotBlank() }?.let(::add)
            messages.filter { it.role == LlmRole.SYSTEM && it.content.isNotBlank() }
                .forEach { add(it.content) }
        }
        val supportsThinking = ThinkingCapabilities.supportsThinking(connection.protocol, modelId)
        val includeReasoning = supportsThinking && thinkingEffort != null && thinkingEffort != ThinkingEffort.OFF
        val mergedMessages = mutableListOf<Pair<String, MutableList<JSONObject>>>()
        fun appendBlocks(role: String, blocks: List<JSONObject>) {
            val last = mergedMessages.lastOrNull()
            if (last != null && last.first == role) {
                last.second.addAll(blocks)
            } else {
                mergedMessages.add(role to blocks.toMutableList())
            }
        }
        for (message in messages) {
            when (message.role) {
                LlmRole.SYSTEM -> Unit
                LlmRole.USER -> {
                    appendBlocks("user", listOf(JSONObject().put("type", "text").put("text", message.content)))
                }
                LlmRole.MODEL -> {
                    val blocks = buildList {
                        if (includeReasoning) message.reasoning.forEach { block ->
                            when {
                                block.redactedData != null -> add(
                                    JSONObject()
                                        .put("type", "redacted_thinking")
                                        .put("data", block.redactedData),
                                )
                                block.signature != null -> add(
                                    JSONObject()
                                        .put("type", "thinking")
                                        .put("thinking", block.text)
                                        .put("signature", block.signature),
                                )
                            }
                        }
                        if (message.content.isNotBlank() || message.toolCalls.isEmpty()) {
                            add(JSONObject().put("type", "text").put("text", message.content))
                        }
                        message.toolCalls.forEachIndexed { index, tc ->
                            add(
                                JSONObject()
                                    .put("type", "tool_use")
                                    .put("id", tc.id.ifBlank { "toolu_$index" })
                                    .put("name", tc.name)
                                    .put("input", parseJsonObject(tc.argumentsJson) ?: JSONObject()),
                            )
                        }
                    }
                    appendBlocks("assistant", blocks)
                }
                LlmRole.TOOL -> {
                    val block = JSONObject()
                        .put("type", "tool_result")
                        .put("tool_use_id", message.toolCallId.orEmpty())
                        .put("content", message.content)
                    if (message.isToolError) {
                        block.put("is_error", true)
                    }
                    appendBlocks("user", listOf(block))
                }
            }
        }
        val jsonMessages = JSONArray()
        mergedMessages.forEach { (role, blocks) ->
            val contentArray = JSONArray()
            blocks.forEach { contentArray.put(it) }
            jsonMessages.put(JSONObject().put("role", role).put("content", contentArray))
        }
        val body = JSONObject()
            .put("model", modelId)
            .put("messages", jsonMessages)
        if (tools.isNotEmpty()) {
            val toolsArray = JSONArray()
            tools.forEach { spec ->
                toolsArray.put(
                    JSONObject()
                        .put("name", spec.name)
                        .put("description", spec.description)
                        .put("input_schema", parseSchemaObject(spec.parametersSchemaJson)),
                )
            }
            body.put("tools", toolsArray)
        }
        if (supportsThinking && thinkingEffort != null && thinkingEffort != ThinkingEffort.OFF) {
            val budget = when (thinkingEffort) {
                ThinkingEffort.LOW -> 1024
                ThinkingEffort.MEDIUM -> 4096
                ThinkingEffort.HIGH -> 8192
                ThinkingEffort.OFF -> 0
            }
            val effectiveMax = maxOf(maxOutputTokens ?: DEFAULT_MAX_TOKENS, budget + 2048)
            body.put("max_tokens", effectiveMax)
            body.put(
                "thinking",
                JSONObject()
                    .put("type", "enabled")
                    .put("budget_tokens", budget),
            )
        } else {
            body.put("max_tokens", maxOutputTokens ?: DEFAULT_MAX_TOKENS)
            body.put("temperature", 0.0)
            if (supportsThinking && thinkingEffort == ThinkingEffort.OFF) {
                body.put("thinking", JSONObject().put("type", "disabled"))
            }
        }
        body.put("stream", true)
        if (systemParts.isNotEmpty()) {
            body.put("system", systemParts.joinToString("\n\n"))
        }
        return ApiHttpRequest(
            url = "${v1Base(connection)}/messages",
            headers = authHeaders(connection),
            body = body.toString(),
        )
    }

    override fun parseStreamEvent(eventType: String?, data: String): ApiStreamEvent {
        val trimmed = data.trim()
        if (trimmed.isEmpty()) return ApiStreamEvent.Ignore
        val root = parseJsonObject(trimmed)
        val type = root?.optString("type")?.takeIf { it.isNotEmpty() } ?: eventType
        if (eventType == "message_stop" || type == "message_stop") {
            return ApiStreamEvent.Done()
        }
        if (eventType == "error" || type == "error") {
            val errObj = root?.optJSONObject("error")
            val errType = errObj?.optString("type")?.lowercase()
            val failure = if (errType == "rate_limit_error" || errType == "overloaded_error") {
                AgentFailure.RATE_LIMITED
            } else {
                AgentFailure.REQUEST_REJECTED
            }
            return ApiStreamEvent.Error(failure)
        }
        if (type == "content_block_start") {
            val block = root?.optJSONObject("content_block") ?: return ApiStreamEvent.Ignore
            val blockIndex = root.optInt("index", 0)
            when (block.optString("type")) {
                "thinking" -> return ApiStreamEvent.Delta(
                    reasoningDeltas = listOf(
                        ApiReasoningDelta(
                            index = blockIndex,
                            text = (block.opt("thinking") as? String).orEmpty(),
                            signature = (block.opt("signature") as? String)?.takeIf { it.isNotEmpty() },
                        ),
                    ),
                )
                "redacted_thinking" -> return ApiStreamEvent.Delta(
                    reasoningDeltas = listOf(
                        ApiReasoningDelta(
                            index = blockIndex,
                            redactedData = (block.opt("data") as? String).orEmpty(),
                        ),
                    ),
                )
            }
            if (block.optString("type") == "tool_use") {
                val id = (block.opt("id") as? String)?.trim().orEmpty()
                val name = (block.opt("name") as? String)?.trim().orEmpty()
                if (name.isNotEmpty()) {
                    return ApiStreamEvent.Delta(
                        toolCallDeltas = listOf(
                            ApiToolCallDelta(
                                index = root.optInt("index", 0),
                                id = id,
                                name = name,
                            ),
                        ),
                    )
                }
            }
            return ApiStreamEvent.Ignore
        }
        if (type == "content_block_delta") {
            val delta = root?.optJSONObject("delta") ?: return ApiStreamEvent.Ignore
            return when (delta.optString("type")) {
                "text_delta" -> (delta.opt("text") as? String)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { ApiStreamEvent.Delta(text = it) }
                    ?: ApiStreamEvent.Ignore
                "thinking_delta" -> (delta.opt("thinking") as? String)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let {
                        ApiStreamEvent.Delta(
                            thinking = it,
                            reasoningDeltas = listOf(ApiReasoningDelta(index = root.optInt("index", 0), text = it)),
                        )
                    }
                    ?: ApiStreamEvent.Ignore
                "signature_delta" -> (delta.opt("signature") as? String)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let {
                        ApiStreamEvent.Delta(
                            reasoningDeltas = listOf(ApiReasoningDelta(index = root.optInt("index", 0), signature = it)),
                        )
                    }
                    ?: ApiStreamEvent.Ignore
                "input_json_delta" -> (delta.opt("partial_json") as? String)
                    ?.let { partial ->
                        ApiStreamEvent.Delta(
                            toolCallDeltas = listOf(
                                ApiToolCallDelta(
                                    index = root.optInt("index", 0),
                                    argumentsDelta = partial,
                                ),
                            ),
                        )
                    }
                    ?: ApiStreamEvent.Ignore
                else -> ApiStreamEvent.Ignore
            }
        }
        if (type == "message_delta") {
            val stopReason = root?.optJSONObject("delta")?.optString("stop_reason")
                ?.takeIf { it.isNotEmpty() }
                ?: return ApiStreamEvent.Ignore
            return ApiStreamEvent.Delta(finishReason = mapAnthropicStopReason(stopReason))
        }
        return ApiStreamEvent.Ignore
    }

    private fun mapAnthropicStopReason(reason: String): LlmFinishReason =
        when (reason.lowercase()) {
            "end_turn", "stop_sequence" -> LlmFinishReason.STOP
            "tool_use" -> LlmFinishReason.TOOL_CALLS
            "max_tokens" -> LlmFinishReason.MAX_TOKENS
            else -> LlmFinishReason.OTHER
        }

    private fun v1Base(connection: ProviderConnection): String {
        val base = normalizedBase(connection)
        return if (base.endsWith("/v1")) base else "$base/v1"
    }

    private fun authHeaders(connection: ProviderConnection): Map<String, String> = buildMap {
        put("anthropic-version", ANTHROPIC_VERSION)
        val key = connection.apiKey.trim()
        if (key.isNotEmpty()) put("x-api-key", key)
    }
}

internal object GeminiContentProtocol : ModelProtocol {
    private val ERROR_FINISH_REASONS = setOf(
        "MALFORMED_FUNCTION_CALL",
        "SAFETY",
        "IMAGE_SAFETY",
        "RECITATION",
        "BLOCKLIST",
        "PROHIBITED_CONTENT",
        "SPII",
        "UNEXPECTED_TOOL_CALL",
    )

    override fun buildListModelsRequest(connection: ProviderConnection): ApiHttpRequest = ApiHttpRequest(
        url = "${v1BetaBase(connection)}/models",
        headers = authHeaders(connection),
    )

    override fun parseModelIds(body: String): List<String> {
        val models = parseJsonObject(body)?.optJSONArray("models") ?: return emptyList()
        return buildList {
            for (index in 0 until models.length()) {
                val entry = models.optJSONObject(index) ?: continue
                val methods = entry.optJSONArray("supportedGenerationMethods")
                if (methods != null && !containsString(methods, "generateContent")) continue
                val rawName = (entry.opt("name") as? String)?.trim().orEmpty()
                val id = rawName.removePrefix("models/").trim()
                if (id.isNotEmpty()) add(id)
            }
        }.distinct()
    }

    override fun buildStreamRequest(
        connection: ProviderConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildContentRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        thinkingEffort = thinkingEffort,
    )

    private fun buildContentRequest(
        connection: ProviderConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest {
        val systemParts = buildList {
            systemInstruction?.takeIf { it.isNotBlank() }?.let(::add)
            messages.filter { it.role == LlmRole.SYSTEM && it.content.isNotBlank() }
                .forEach { add(it.content) }
        }
        val contents = JSONArray()
        var pendingToolParts: JSONArray? = null
        fun flushPendingToolParts() {
            val parts = pendingToolParts ?: return
            pendingToolParts = null
            if (parts.length() > 0) {
                contents.put(JSONObject().put("role", "user").put("parts", parts))
            }
        }
        messages.filter { it.role != LlmRole.SYSTEM }.forEach { message ->
            if (message.role == LlmRole.TOOL) {
                val parts = pendingToolParts ?: JSONArray().also { pendingToolParts = it }
                val responseValue: Any = parseJsonObject(message.content) ?: message.content
                val responsePayload = JSONObject().put(
                    if (message.isToolError) "error" else "result",
                    responseValue,
                )
                val functionResponse = JSONObject()
                    .put("name", message.toolName.orEmpty())
                    .put("response", responsePayload)
                message.toolCallId?.takeIf { it.isNotEmpty() }?.let { functionResponse.put("id", it) }
                parts.put(JSONObject().put("functionResponse", functionResponse))
            } else {
                flushPendingToolParts()
                when (message.role) {
                    LlmRole.USER -> {
                        contents.put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", message.content))),
                        )
                    }
                    LlmRole.MODEL -> {
                        val parts = JSONArray()
                        if (message.content.isNotBlank() || message.toolCalls.isEmpty()) {
                            parts.put(JSONObject().put("text", message.content))
                        }
                        message.toolCalls.forEach { tc ->
                            val functionCall = JSONObject()
                                .put("name", tc.name)
                                .put("args", parseJsonObject(tc.argumentsJson) ?: JSONObject())
                            tc.id.takeIf { it.isNotEmpty() }?.let { functionCall.put("id", it) }
                            val part = JSONObject().put("functionCall", functionCall)
                            tc.thoughtSignature?.let { part.put("thoughtSignature", it) }
                            parts.put(part)
                        }
                        contents.put(JSONObject().put("role", "model").put("parts", parts))
                    }
                    LlmRole.SYSTEM, LlmRole.TOOL -> Unit
                }
            }
        }
        flushPendingToolParts()

        val generationConfig = JSONObject().put("temperature", 0.0)
        maxOutputTokens?.let { generationConfig.put("maxOutputTokens", it) }
        val supportsThinking = ThinkingCapabilities.supportsThinking(connection.protocol, modelId)
        if (supportsThinking && thinkingEffort != null) {
            val thinkingConfig = when (val thinking = ThinkingCapabilities.geminiThinking(modelId, thinkingEffort)) {
                is GeminiThinking.Level -> JSONObject()
                    .put("thinkingLevel", thinking.level)
                    .put("includeThoughts", thinking.includeThoughts)
                is GeminiThinking.Budget -> JSONObject()
                    .put("thinkingBudget", thinking.budget)
                    .put("includeThoughts", thinking.includeThoughts)
                GeminiThinking.ZeroBudget -> JSONObject()
                    .put("thinkingBudget", 0)
                    .put("includeThoughts", false)
            }
            generationConfig.put("thinkingConfig", thinkingConfig)
        }

        val body = JSONObject()
            .put("contents", contents)
            .put("generationConfig", generationConfig)
        if (tools.isNotEmpty()) {
            val declarations = JSONArray()
            tools.forEach { spec ->
                declarations.put(
                    JSONObject()
                        .put("name", spec.name)
                        .put("description", spec.description)
                        .put("parameters", parseSchemaObject(spec.parametersSchemaJson)),
                )
            }
            body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations)))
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
        return ApiHttpRequest(
            url = "${v1BetaBase(connection)}/models/${modelId.removePrefix("models/")}:streamGenerateContent?alt=sse",
            headers = authHeaders(connection),
            body = body.toString(),
        )
    }

    override fun parseStreamEvent(eventType: String?, data: String): ApiStreamEvent {
        val trimmed = data.trim()
        if (trimmed.isEmpty()) return ApiStreamEvent.Ignore
        val root = parseJsonObject(trimmed) ?: return ApiStreamEvent.Ignore
        if (root.has("error") && !root.isNull("error")) {
            val errObj = root.optJSONObject("error")
            val code = errObj?.optInt("code", -1)
            val status = errObj?.optString("status")?.uppercase()
            val failure = if (code == 429 || status == "RESOURCE_EXHAUSTED") {
                AgentFailure.RATE_LIMITED
            } else {
                AgentFailure.REQUEST_REJECTED
            }
            return ApiStreamEvent.Error(failure)
        }
        val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }
        if (blockReason != null) {
            return ApiStreamEvent.Error(AgentFailure.REQUEST_REJECTED)
        }
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: return ApiStreamEvent.Ignore
        val finishReasonRaw = candidate.optString("finishReason").takeIf { it.isNotEmpty() }
        if (finishReasonRaw != null && finishReasonRaw.uppercase() in ERROR_FINISH_REASONS) {
            return ApiStreamEvent.Error(AgentFailure.REQUEST_REJECTED)
        }
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts")
        val (text, thinking, toolCalls) = if (parts != null) {
            parseGeminiParts(parts)
        } else {
            Triple("", "", emptyList())
        }
        val finishReason = finishReasonRaw?.let { mapGeminiFinishReason(it, toolCalls.isNotEmpty()) }
        return if (text.isEmpty() && thinking.isEmpty() && toolCalls.isEmpty() && finishReason == null) {
            ApiStreamEvent.Ignore
        } else {
            ApiStreamEvent.Delta(
                text = text,
                thinking = thinking,
                toolCalls = toolCalls,
                finishReason = finishReason,
            )
        }
    }

    private fun parseGeminiParts(parts: JSONArray): Triple<String, String, List<LlmToolCall>> {
        val textBuilder = StringBuilder()
        val thinkingBuilder = StringBuilder()
        val toolCalls = mutableListOf<LlmToolCall>()
        for (index in 0 until parts.length()) {
            val part = parts.optJSONObject(index) ?: continue
            val fc = part.optJSONObject("functionCall")
            if (fc != null) {
                val name = (fc.opt("name") as? String)?.trim().orEmpty()
                if (name.isNotEmpty()) {
                    val id = (fc.opt("id") as? String)?.trim().orEmpty()
                    val args = fc.optJSONObject("args")?.toString() ?: "{}"
                    val signature = (part.opt("thoughtSignature") as? String)?.takeIf { it.isNotEmpty() }
                    toolCalls.add(LlmToolCall(id = id, name = name, argumentsJson = args, thoughtSignature = signature))
                }
                continue
            }
            val text = part.opt("text") as? String ?: continue
            if (part.optBoolean("thought", false)) {
                thinkingBuilder.append(text)
            } else {
                textBuilder.append(text)
            }
        }
        return Triple(textBuilder.toString(), thinkingBuilder.toString(), toolCalls)
    }

    private fun mapGeminiFinishReason(reason: String, hasToolCalls: Boolean): LlmFinishReason =
        when (reason.uppercase()) {
            "STOP" -> if (hasToolCalls) LlmFinishReason.TOOL_CALLS else LlmFinishReason.STOP
            "MAX_TOKENS" -> LlmFinishReason.MAX_TOKENS
            "MALFORMED_FUNCTION_CALL" -> LlmFinishReason.MALFORMED_FUNCTION_CALL
            "SAFETY", "IMAGE_SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII" -> LlmFinishReason.SAFETY
            else -> if (hasToolCalls) LlmFinishReason.TOOL_CALLS else LlmFinishReason.OTHER
        }

    private fun v1BetaBase(connection: ProviderConnection): String {
        val base = normalizedBase(connection)
        return if (base.endsWith("/v1beta")) base else "$base/v1beta"
    }

    private fun authHeaders(connection: ProviderConnection): Map<String, String> =
        connection.apiKey.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { mapOf("x-goog-api-key" to it) }
            ?: emptyMap()
}

private fun parseSchemaObject(schemaJson: String): JSONObject =
    parseJsonObject(schemaJson) ?: JSONObject("{\"type\":\"object\",\"properties\":{}}")

private fun normalizedBase(connection: ProviderConnection): String =
    connection.effectiveBaseUrl()

private fun parseJsonObject(body: String): JSONObject? = try {
    JSONObject(body)
} catch (_: JSONException) {
    null
}

private fun parseDataModelIds(body: String): List<String> {
    val data = parseJsonObject(body)?.optJSONArray("data") ?: return emptyList()
    return buildList {
        for (index in 0 until data.length()) {
            val id = (data.optJSONObject(index)?.opt("id") as? String)?.trim().orEmpty()
            if (id.isNotEmpty()) add(id)
        }
    }.distinct()
}

private fun containsString(array: JSONArray, target: String): Boolean {
    for (index in 0 until array.length()) {
        if ((array.opt(index) as? String) == target) return true
    }
    return false
}

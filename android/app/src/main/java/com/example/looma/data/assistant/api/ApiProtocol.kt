package com.example.looma.data.assistant.api

import com.example.looma.data.assistant.ApiConnection
import com.example.looma.data.assistant.ApiProvider
import com.example.looma.data.assistant.GeminiThinking
import com.example.looma.data.assistant.GenerationError
import com.example.looma.data.assistant.ThinkingCapabilities
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmFinishReason
import com.example.looma.data.assistant.runtime.LlmGenerateResponse
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmReasoningBlock
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmToolCall
import com.example.looma.data.assistant.runtime.ThinkingStreamParser
import com.example.looma.data.assistant.tools.ToolSpec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class ApiHttpRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

internal sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>
    data class Failure(
        val error: GenerationError,
        val httpStatus: Int? = null,
    ) : ApiResult<Nothing>
}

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
    data class Error(val error: GenerationError) : ApiStreamEvent
    data object Ignore : ApiStreamEvent
}

internal interface ApiProtocol {
    fun buildListModelsRequest(connection: ApiConnection): ApiHttpRequest
    fun parseModelIds(body: String): List<String>
    fun buildGenerateRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String? = null,
        tools: List<ToolSpec> = emptyList(),
        maxOutputTokens: Int? = null,
        responseMimeType: String? = null,
        thinkingEffort: ThinkingEffort? = null,
    ): ApiHttpRequest
    fun parseGeneratedResponse(body: String): ApiResult<LlmGenerateResponse>
    fun buildStreamRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String? = null,
        tools: List<ToolSpec> = emptyList(),
        maxOutputTokens: Int? = null,
        responseMimeType: String? = null,
        thinkingEffort: ThinkingEffort? = null,
    ): ApiHttpRequest
    fun parseStreamEvent(eventType: String?, data: String): ApiStreamEvent
}

internal fun ApiProvider.protocol(): ApiProtocol = when (this) {
    ApiProvider.OpenAiCompatible, ApiProvider.Custom -> OpenAiCompatibleProtocol
    ApiProvider.Anthropic -> AnthropicProtocol
    ApiProvider.Gemini -> GeminiApiProtocol
}

internal object OpenAiCompatibleProtocol : ApiProtocol {
    override fun buildListModelsRequest(connection: ApiConnection): ApiHttpRequest = ApiHttpRequest(
        url = "${normalizedBase(connection)}/models",
        headers = authHeaders(connection),
    )

    override fun parseModelIds(body: String): List<String> = parseDataModelIds(body)

    override fun buildGenerateRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        responseMimeType: String?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildChatRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        responseMimeType = responseMimeType,
        thinkingEffort = thinkingEffort,
        stream = false,
    )

    override fun buildStreamRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        responseMimeType: String?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildChatRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        responseMimeType = responseMimeType,
        thinkingEffort = thinkingEffort,
        stream = true,
    )

    private fun buildChatRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        responseMimeType: String?,
        thinkingEffort: ThinkingEffort?,
        stream: Boolean,
    ): ApiHttpRequest {
        val jsonMessages = JSONArray()
        systemInstruction?.takeIf { it.isNotBlank() }?.let {
            jsonMessages.put(JSONObject().put("role", "system").put("content", it))
        }
        messages.forEach { message ->
            when (message.role) {
                LlmRole.System -> {
                    jsonMessages.put(JSONObject().put("role", "system").put("content", message.content))
                }
                LlmRole.User -> {
                    jsonMessages.put(JSONObject().put("role", "user").put("content", message.content))
                }
                LlmRole.Model -> {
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
                                            .put("arguments", tc.argumentsJson),
                                    ),
                            )
                        }
                        obj.put("tool_calls", toolCallsArray)
                    }
                    jsonMessages.put(obj)
                }
                LlmRole.Tool -> {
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
        if (stream) {
            body.put("stream", true)
        }
        maxOutputTokens?.let {
            body.put("max_tokens", it)
        }
        if (responseMimeType == "application/json") {
            body.put("response_format", JSONObject().put("type", "json_object"))
        }
        if (thinkingEffort != null && thinkingEffort != ThinkingEffort.Off) {
            val effortStr = when (thinkingEffort) {
                ThinkingEffort.Low -> "low"
                ThinkingEffort.Medium -> "medium"
                ThinkingEffort.High -> "high"
                ThinkingEffort.Off -> "none"
            }
            body.put("reasoning_effort", effortStr)
        } else {
            val reasoningModel = thinkingEffort == ThinkingEffort.Off &&
                ThinkingCapabilities.supportsThinking(connection.provider, modelId)
            if (reasoningModel) {
                body.put("reasoning_effort", ThinkingCapabilities.openAiOffReasoningEffort(modelId))
            } else {
                body.put("temperature", 0.0)
            }
        }
        return ApiHttpRequest(
            url = "${normalizedBase(connection)}/chat/completions",
            headers = authHeaders(connection),
            body = body.toString(),
        )
    }

    override fun parseGeneratedResponse(body: String): ApiResult<LlmGenerateResponse> {
        val root = parseJsonObject(body)
            ?: return ApiResult.Failure(GenerationError.Failed("Invalid JSON response"))
        val choice = root.optJSONArray("choices")?.optJSONObject(0)
            ?: return ApiResult.Failure(GenerationError.Failed("Empty response"))
        val message = choice.optJSONObject("message")
            ?: return ApiResult.Failure(GenerationError.Failed("Empty response"))
        val rawText = when (val content = message.opt("content")) {
            is String -> content
            is JSONArray -> joinTypedTextParts(content).orEmpty()
            else -> ""
        }
        val (visibleText, inlineThinking) = stripInlineThinking(rawText)
        val fieldThinking = ((message.opt("reasoning_content") as? String)
            ?: (message.opt("reasoning") as? String)).orEmpty()
        val thinking = fieldThinking + inlineThinking
        val toolCalls = parseOpenAiToolCalls(message.optJSONArray("tool_calls"))
        val finishReason = choice.optString("finish_reason")
            .takeIf { it.isNotEmpty() }
            ?.let { mapOpenAiFinishReason(it, toolCalls.isNotEmpty()) }
        if (visibleText.isEmpty() && toolCalls.isEmpty()) {
            return ApiResult.Failure(GenerationError.Failed("Empty response"))
        }
        return ApiResult.Success(
            LlmGenerateResponse(
                text = visibleText,
                thinking = thinking,
                toolCalls = toolCalls,
                finishReason = finishReason,
            ),
        )
    }

    override fun parseStreamEvent(eventType: String?, data: String): ApiStreamEvent {
        val trimmed = data.trim()
        if (trimmed.isEmpty()) return ApiStreamEvent.Ignore
        if (trimmed == "[DONE]") return ApiStreamEvent.Done()
        val root = parseJsonObject(trimmed) ?: return ApiStreamEvent.Ignore
        if (root.has("error") && !root.isNull("error")) {
            val errObj = root.optJSONObject("error")
            val error = if (errObj != null) {
                val code = errObj.opt("code")?.toString()?.lowercase()
                val type = errObj.optString("type").lowercase()
                val message = (errObj.opt("message") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                if (code == "429" || code == "rate_limit_exceeded" || type == "rate_limit_error" || type == "insufficient_quota") {
                    GenerationError.QuotaExceeded
                } else {
                    GenerationError.Failed(message)
                }
            } else {
                val message = (root.opt("error") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                GenerationError.Failed(message)
            }
            return ApiStreamEvent.Error(error)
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

    private fun parseOpenAiToolCalls(array: JSONArray?): List<LlmToolCall> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                val fn = obj.optJSONObject("function") ?: continue
                val name = (fn.opt("name") as? String)?.trim().orEmpty()
                if (name.isEmpty()) continue
                val id = (obj.opt("id") as? String)?.trim().orEmpty()
                val args = (fn.opt("arguments") as? String)?.takeIf { it.isNotBlank() } ?: "{}"
                add(LlmToolCall(id = id, name = name, argumentsJson = args))
            }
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

    private fun authHeaders(connection: ApiConnection): Map<String, String> =
        connection.apiKey.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { mapOf("Authorization" to "Bearer $it") }
            ?: emptyMap()
}

internal object AnthropicProtocol : ApiProtocol {
    private const val ANTHROPIC_VERSION = "2023-06-01"
    private const val MAX_TOKENS = 2048

    override fun buildListModelsRequest(connection: ApiConnection): ApiHttpRequest = ApiHttpRequest(
        url = "${v1Base(connection)}/models",
        headers = authHeaders(connection),
    )

    override fun parseModelIds(body: String): List<String> = parseDataModelIds(body)

    override fun buildGenerateRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        responseMimeType: String?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildMessagesRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        thinkingEffort = thinkingEffort,
        stream = false,
    )

    override fun buildStreamRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        responseMimeType: String?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildMessagesRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        thinkingEffort = thinkingEffort,
        stream = true,
    )

    private fun buildMessagesRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
        stream: Boolean,
    ): ApiHttpRequest {
        val systemParts = buildList {
            systemInstruction?.takeIf { it.isNotBlank() }?.let(::add)
            messages.filter { it.role == LlmRole.System && it.content.isNotBlank() }
                .forEach { add(it.content) }
        }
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
                LlmRole.System -> Unit
                LlmRole.User -> {
                    appendBlocks("user", listOf(JSONObject().put("type", "text").put("text", message.content)))
                }
                LlmRole.Model -> {
                    val blocks = buildList {
                        message.reasoning.forEach { block ->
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
                LlmRole.Tool -> {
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
        if (thinkingEffort != null && thinkingEffort != ThinkingEffort.Off) {
            val budget = when (thinkingEffort) {
                ThinkingEffort.Low -> 1024
                ThinkingEffort.Medium -> 4096
                ThinkingEffort.High -> 8192
                ThinkingEffort.Off -> 0
            }
            val effectiveMax = maxOf(maxOutputTokens ?: MAX_TOKENS, budget + 2048)
            body.put("max_tokens", effectiveMax)
            body.put(
                "thinking",
                JSONObject()
                    .put("type", "enabled")
                    .put("budget_tokens", budget),
            )
        } else {
            body.put("max_tokens", maxOutputTokens ?: MAX_TOKENS)
            body.put("temperature", 0.0)
            if (thinkingEffort == ThinkingEffort.Off) {
                body.put("thinking", JSONObject().put("type", "disabled"))
            }
        }
        if (stream) {
            body.put("stream", true)
        }
        if (systemParts.isNotEmpty()) {
            body.put("system", systemParts.joinToString("\n\n"))
        }
        return ApiHttpRequest(
            url = "${v1Base(connection)}/messages",
            headers = authHeaders(connection),
            body = body.toString(),
        )
    }

    override fun parseGeneratedResponse(body: String): ApiResult<LlmGenerateResponse> {
        val root = parseJsonObject(body)
            ?: return ApiResult.Failure(GenerationError.Failed("Invalid JSON response"))
        val parts = root.optJSONArray("content")
            ?: return ApiResult.Failure(GenerationError.Failed("Empty response"))
        val textBuilder = StringBuilder()
        val thinkingBuilder = StringBuilder()
        val toolCalls = mutableListOf<LlmToolCall>()
        val reasoning = mutableListOf<LlmReasoningBlock>()
        for (index in 0 until parts.length()) {
            val part = parts.optJSONObject(index) ?: continue
            when (part.optString("type")) {
                "text" -> (part.opt("text") as? String)?.let(textBuilder::append)
                "thinking" -> {
                    val thinking = (part.opt("thinking") as? String).orEmpty()
                    thinkingBuilder.append(thinking)
                    reasoning.add(
                        LlmReasoningBlock(
                            text = thinking,
                            signature = (part.opt("signature") as? String)?.takeIf { it.isNotEmpty() },
                        ),
                    )
                }
                "redacted_thinking" -> (part.opt("data") as? String)?.let {
                    reasoning.add(LlmReasoningBlock(redactedData = it))
                }
                "tool_use" -> {
                    val name = (part.opt("name") as? String)?.trim().orEmpty()
                    if (name.isNotEmpty()) {
                        val id = (part.opt("id") as? String)?.trim().orEmpty()
                        val inputJson = part.optJSONObject("input")?.toString() ?: "{}"
                        toolCalls.add(LlmToolCall(id = id, name = name, argumentsJson = inputJson))
                    }
                }
            }
        }
        val text = textBuilder.toString()
        val finishReason = root.optString("stop_reason")
            .takeIf { it.isNotEmpty() }
            ?.let { mapAnthropicStopReason(it, toolCalls.isNotEmpty()) }
        if (text.isEmpty() && toolCalls.isEmpty()) {
            return ApiResult.Failure(GenerationError.Failed("Empty response"))
        }
        return ApiResult.Success(
            LlmGenerateResponse(
                text = text,
                thinking = thinkingBuilder.toString(),
                toolCalls = toolCalls,
                finishReason = finishReason,
                reasoning = reasoning,
            ),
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
            val message = (errObj?.opt("message") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                ?: (root?.opt("message") as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val error = if (errType == "rate_limit_error") {
                GenerationError.QuotaExceeded
            } else {
                GenerationError.Failed(message)
            }
            return ApiStreamEvent.Error(error)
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
            return ApiStreamEvent.Delta(finishReason = mapAnthropicStopReason(stopReason, false))
        }
        return ApiStreamEvent.Ignore
    }

    private fun mapAnthropicStopReason(reason: String, hasToolCalls: Boolean): LlmFinishReason =
        when (reason.lowercase()) {
            "end_turn", "stop_sequence" -> if (hasToolCalls) LlmFinishReason.TOOL_CALLS else LlmFinishReason.STOP
            "tool_use" -> LlmFinishReason.TOOL_CALLS
            "max_tokens" -> LlmFinishReason.MAX_TOKENS
            else -> if (hasToolCalls) LlmFinishReason.TOOL_CALLS else LlmFinishReason.OTHER
        }

    private fun v1Base(connection: ApiConnection): String {
        val base = normalizedBase(connection)
        return if (base.endsWith("/v1")) base else "$base/v1"
    }

    private fun authHeaders(connection: ApiConnection): Map<String, String> = buildMap {
        put("anthropic-version", ANTHROPIC_VERSION)
        val key = connection.apiKey.trim()
        if (key.isNotEmpty()) put("x-api-key", key)
    }
}

internal object GeminiApiProtocol : ApiProtocol {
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

    override fun buildListModelsRequest(connection: ApiConnection): ApiHttpRequest = ApiHttpRequest(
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

    override fun buildGenerateRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        responseMimeType: String?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildContentRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        responseMimeType = responseMimeType,
        thinkingEffort = thinkingEffort,
        action = "generateContent",
    )

    override fun buildStreamRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        responseMimeType: String?,
        thinkingEffort: ThinkingEffort?,
    ): ApiHttpRequest = buildContentRequest(
        connection = connection,
        modelId = modelId,
        messages = messages,
        systemInstruction = systemInstruction,
        tools = tools,
        maxOutputTokens = maxOutputTokens,
        responseMimeType = responseMimeType,
        thinkingEffort = thinkingEffort,
        action = "streamGenerateContent?alt=sse",
    )

    private fun buildContentRequest(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String?,
        tools: List<ToolSpec>,
        maxOutputTokens: Int?,
        responseMimeType: String?,
        thinkingEffort: ThinkingEffort?,
        action: String,
    ): ApiHttpRequest {
        val systemParts = buildList {
            systemInstruction?.takeIf { it.isNotBlank() }?.let(::add)
            messages.filter { it.role == LlmRole.System && it.content.isNotBlank() }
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
        messages.filter { it.role != LlmRole.System }.forEach { message ->
            if (message.role == LlmRole.Tool) {
                val parts = pendingToolParts ?: JSONArray().also { pendingToolParts = it }
                val responsePayload = JSONObject().put(
                    if (message.isToolError) "error" else "result",
                    message.content,
                )
                val functionResponse = JSONObject()
                    .put("name", message.toolName.orEmpty())
                    .put("response", responsePayload)
                message.toolCallId?.takeIf { it.isNotEmpty() }?.let { functionResponse.put("id", it) }
                parts.put(JSONObject().put("functionResponse", functionResponse))
            } else {
                flushPendingToolParts()
                when (message.role) {
                    LlmRole.User -> {
                        contents.put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", message.content))),
                        )
                    }
                    LlmRole.Model -> {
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
                    LlmRole.System, LlmRole.Tool -> Unit
                }
            }
        }
        flushPendingToolParts()

        val generationConfig = JSONObject().put("temperature", 0.0)
        maxOutputTokens?.let { generationConfig.put("maxOutputTokens", it) }
        responseMimeType?.takeIf { it.isNotBlank() }?.let { generationConfig.put("responseMimeType", it) }
        if (thinkingEffort != null) {
            val supportsThinking = ThinkingCapabilities.supportsThinking(connection.provider, modelId)
            val thinkingConfig = when (val thinking = ThinkingCapabilities.geminiThinking(modelId, thinkingEffort)) {
                is GeminiThinking.Level ->
                    if (thinkingEffort == ThinkingEffort.Off && !supportsThinking) {
                        null
                    } else {
                        JSONObject()
                            .put("thinkingLevel", thinking.level)
                            .put("includeThoughts", thinking.includeThoughts)
                    }
                GeminiThinking.ZeroBudget ->
                    if (supportsThinking) {
                        JSONObject()
                            .put("thinkingBudget", 0)
                            .put("includeThoughts", false)
                    } else {
                        null
                    }
            }
            thinkingConfig?.let { generationConfig.put("thinkingConfig", it) }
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
            url = "${v1BetaBase(connection)}/models/${modelId.removePrefix("models/")}:$action",
            headers = authHeaders(connection),
            body = body.toString(),
        )
    }

    override fun parseGeneratedResponse(body: String): ApiResult<LlmGenerateResponse> {
        val root = parseJsonObject(body)
            ?: return ApiResult.Failure(GenerationError.Failed("Invalid JSON response"))
        val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }
        if (blockReason != null) {
            return ApiResult.Failure(GenerationError.Failed("Prompt blocked: $blockReason"))
        }
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
            ?: return ApiResult.Failure(GenerationError.Failed("Empty response"))
        val finishReasonRaw = candidate.optString("finishReason").takeIf { it.isNotEmpty() }
        val finishMessage = candidate.optString("finishMessage").takeIf { it.isNotEmpty() }
        if (finishReasonRaw != null && finishReasonRaw.uppercase() in ERROR_FINISH_REASONS) {
            return ApiResult.Failure(GenerationError.Failed(finishMessage ?: "Generation stopped: $finishReasonRaw"))
        }
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts")
            ?: return ApiResult.Failure(
                GenerationError.Failed(finishMessage ?: finishReasonRaw?.let { "Empty response ($it)" } ?: "Empty response"),
            )
        val (text, thinking, toolCalls) = parseGeminiParts(parts)
        val finishReason = finishReasonRaw?.let { mapGeminiFinishReason(it, toolCalls.isNotEmpty()) }
        if (text.isEmpty() && toolCalls.isEmpty()) {
            return ApiResult.Failure(
                GenerationError.Failed(finishMessage ?: finishReasonRaw?.let { "Empty response ($it)" } ?: "Empty response"),
            )
        }
        return ApiResult.Success(
            LlmGenerateResponse(
                text = text,
                thinking = thinking,
                toolCalls = toolCalls,
                finishReason = finishReason,
            ),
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
            val message = (errObj?.opt("message") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                ?: (root.opt("error") as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val error = if (code == 429 || status == "RESOURCE_EXHAUSTED") {
                GenerationError.QuotaExceeded
            } else {
                GenerationError.Failed(message)
            }
            return ApiStreamEvent.Error(error)
        }
        val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }
        if (blockReason != null) {
            return ApiStreamEvent.Error(GenerationError.Failed("Prompt blocked: $blockReason"))
        }
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: return ApiStreamEvent.Ignore
        val finishReasonRaw = candidate.optString("finishReason").takeIf { it.isNotEmpty() }
        val finishMessage = candidate.optString("finishMessage").takeIf { it.isNotEmpty() }
        if (finishReasonRaw != null && finishReasonRaw.uppercase() in ERROR_FINISH_REASONS) {
            return ApiStreamEvent.Error(GenerationError.Failed(finishMessage ?: "Generation stopped: $finishReasonRaw"))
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

    private fun v1BetaBase(connection: ApiConnection): String {
        val base = normalizedBase(connection)
        return if (base.endsWith("/v1beta")) base else "$base/v1beta"
    }

    private fun authHeaders(connection: ApiConnection): Map<String, String> =
        connection.apiKey.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { mapOf("x-goog-api-key" to it) }
            ?: emptyMap()
}

private fun stripInlineThinking(rawText: String): Pair<String, String> {
    if (rawText.isEmpty()) return "" to ""
    val parser = ThinkingStreamParser()
    val (v1, t1) = parser.feed(rawText)
    val (v2, t2) = parser.flush()
    return (v1 + v2) to (t1 + t2)
}

private fun parseSchemaObject(schemaJson: String): JSONObject =
    parseJsonObject(schemaJson) ?: JSONObject(ToolSpec.DEFAULT_PARAMETERS_SCHEMA_JSON)

private fun normalizedBase(connection: ApiConnection): String =
    connection.baseUrl.trim().trimEnd('/')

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

private fun joinTypedTextParts(array: JSONArray): String? = buildString {
    for (index in 0 until array.length()) {
        val part = array.optJSONObject(index) ?: continue
        if (part.optString("type") != "text") continue
        val text = part.opt("text") as? String ?: continue
        append(text)
    }
}.takeIf { it.isNotEmpty() }

private fun containsString(array: JSONArray, target: String): Boolean {
    for (index in 0 until array.length()) {
        if ((array.opt(index) as? String) == target) return true
    }
    return false
}

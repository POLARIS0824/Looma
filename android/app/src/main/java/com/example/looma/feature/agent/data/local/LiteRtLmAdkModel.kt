package com.example.looma.feature.agent.data.local

import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.types.Content as AdkContent
import com.google.adk.kt.types.FinishReason
import com.google.adk.kt.types.FunctionCall as AdkFunctionCall
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Part as AdkPart
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type as AdkSchemaType
import com.google.ai.edge.litertlm.Role as LiteRtLmRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject

internal class LiteRtLmAdkModel(
    private val runtime: LocalInferenceRuntime,
    private val modelId: String,
    private val effort: ThinkingEffort,
    override val name: String = modelId,
) : Model {
    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> = flow {
        val inferenceRequest = request.toInferenceRequest(modelId = modelId, effort = effort)
        val parser = ThinkingStreamParser()
        val visibleAll = StringBuilder()
        val thinkingAll = StringBuilder()
        val collectedCalls = mutableListOf<AdkFunctionCall>()
        var finishReason = FinishReason.STOP

        try {
            runtime.stream(inferenceRequest).collect { chunk ->
                val channelThought = filterControlTokens(chunk.thought)
                val rawText = filterControlTokens(chunk.text)
                val (visibleChunk, inlineThought) = if (rawText.isNotEmpty()) {
                    parser.feed(rawText)
                } else {
                    "" to ""
                }
                val thoughtChunk = channelThought + inlineThought

                if (thoughtChunk.isNotEmpty()) thinkingAll.append(thoughtChunk)
                if (visibleChunk.isNotEmpty()) visibleAll.append(visibleChunk)

                val calls = chunk.toolCalls.map { call ->
                    AdkFunctionCall(name = call.name, args = call.arguments)
                }
                if (calls.isNotEmpty()) collectedCalls.addAll(calls)

                if (stream) {
                    val partialParts = buildList {
                        if (thoughtChunk.isNotEmpty()) add(AdkPart(text = thoughtChunk, thought = true))
                        if (visibleChunk.isNotEmpty()) add(AdkPart(text = visibleChunk))
                    }
                    if (partialParts.isNotEmpty()) {
                        emit(
                            LlmResponse(
                                content = AdkContent(role = "model", parts = partialParts),
                                partial = true,
                            ),
                        )
                    }
                }

                if (visibleAll.length > MAX_OUTPUT_CHARS) {
                    throw OutputLimitReached()
                }
            }

            val (remVisible, remThought) = parser.flush()
            if (remThought.isNotEmpty()) thinkingAll.append(remThought)
            if (remVisible.isNotEmpty()) visibleAll.append(remVisible)
            if (stream && (remThought.isNotEmpty() || remVisible.isNotEmpty())) {
                val tailParts = buildList {
                    if (remThought.isNotEmpty()) add(AdkPart(text = remThought, thought = true))
                    if (remVisible.isNotEmpty()) add(AdkPart(text = remVisible))
                }
                emit(
                    LlmResponse(
                        content = AdkContent(role = "model", parts = tailParts),
                        partial = true,
                    ),
                )
            }
        } catch (_: OutputLimitReached) {
            runtime.cancelActive()
            finishReason = FinishReason.MAX_TOKENS
        }

        val finalParts = buildList {
            if (thinkingAll.isNotEmpty()) add(AdkPart(text = thinkingAll.toString(), thought = true))
            if (visibleAll.isNotEmpty()) add(AdkPart(text = visibleAll.toString()))
            collectedCalls.forEach { call -> add(AdkPart(functionCall = call)) }
        }
        emit(
            LlmResponse(
                content = AdkContent(role = "model", parts = finalParts),
                partial = false,
                finishReason = finishReason,
            ),
        )
    }

    private class OutputLimitReached : Exception()

    companion object {
        private const val MAX_OUTPUT_CHARS = 12_000
        private val CTRL_TOKEN_REGEX = Regex("<ctrl[^>]*>")

        internal fun filterControlTokens(text: String): String = text.replace(CTRL_TOKEN_REGEX, "")

        internal fun LlmRequest.toInferenceRequest(
            modelId: String,
            effort: ThinkingEffort,
        ): LocalInferenceRequest {
            val systemText = config.systemInstruction?.parts
                ?.mapNotNull { it.text }
                ?.filter { it.isNotBlank() }
                ?.joinToString("\n\n")
                ?.takeIf { it.isNotBlank() }

            val messages = contents.flatMap { it.toLocalMessages() }
            if (messages.isEmpty()) {
                throw ModelRequestException(AgentFailure.INVALID_CONFIGURATION)
            }
            val toolDescriptions = config.tools
                ?.flatMap { it.functionDeclarations.orEmpty() }
                ?.map { declarationToOpenApiJson(it) }
                .orEmpty()

            return LocalInferenceRequest(
                modelId = modelId,
                effort = effort,
                systemInstruction = systemText,
                history = messages.dropLast(1),
                lastMessage = messages.last(),
                toolDescriptions = toolDescriptions,
            )
        }

        private fun AdkContent.toLocalMessages(): List<LocalInferenceMessage> {
            val textParts = parts
                .filter { it.thought != true }
                .mapNotNull { it.text }
                .filter { it.isNotEmpty() }
                .joinToString("")
            val functionCalls = parts.mapNotNull { it.functionCall }
            val functionResponses = parts.mapNotNull { it.functionResponse }

            val result = mutableListOf<LocalInferenceMessage>()
            if (functionResponses.isNotEmpty()) {
                val responses = functionResponses.map { response ->
                    response.name to anyToJson(response.response).toString()
                }
                result += LocalInferenceMessage(role = LiteRtLmRole.TOOL, toolResponses = responses)
                if (textParts.isNotBlank()) {
                    result += LocalInferenceMessage(role = LiteRtLmRole.USER, text = textParts)
                }
                return result
            }

            val mappedRole = when (role?.lowercase()) {
                "model", "assistant" -> LiteRtLmRole.MODEL
                "system" -> LiteRtLmRole.SYSTEM
                "tool" -> LiteRtLmRole.TOOL
                else -> LiteRtLmRole.USER
            }
            if (mappedRole == LiteRtLmRole.MODEL) {
                val calls = functionCalls.map { call ->
                    @Suppress("UNCHECKED_CAST")
                    val args = call.args.filterValues { it != null } as Map<String, Any>
                    LocalInferenceToolCall(name = call.name, arguments = args)
                }
                if (textParts.isNotEmpty() || calls.isNotEmpty()) {
                    result += LocalInferenceMessage(role = LiteRtLmRole.MODEL, text = textParts, toolCalls = calls)
                }
            } else if (textParts.isNotEmpty()) {
                result += LocalInferenceMessage(role = mappedRole, text = textParts)
            }
            return result
        }

        internal fun declarationToOpenApiJson(declaration: FunctionDeclaration): String {
            val root = JSONObject()
                .put("name", declaration.name)
                .put("description", declaration.description)
            declaration.parameters?.let { params -> root.put("parameters", schemaToJson(params)) }
            declaration.response?.let { resp -> root.put("response", schemaToJson(resp)) }
            return root.toString()
        }

        private fun schemaToJson(schema: Schema): JSONObject {
            val obj = JSONObject()
            schema.type?.let { t ->
                val name = when (t) {
                    AdkSchemaType.OBJECT -> "object"
                    AdkSchemaType.STRING -> "string"
                    AdkSchemaType.INTEGER -> "integer"
                    AdkSchemaType.NUMBER -> "number"
                    AdkSchemaType.BOOLEAN -> "boolean"
                    AdkSchemaType.ARRAY -> "array"
                    AdkSchemaType.NULL -> "null"
                    else -> if (schema.anyOf != null) null else "string"
                }
                if (name != null) obj.put("type", name)
            }
            schema.description?.let { obj.put("description", it) }
            schema.properties?.let { props ->
                val propsObj = JSONObject()
                props.forEach { (key, value) -> propsObj.put(key, schemaToJson(value)) }
                obj.put("properties", propsObj)
            }
            schema.items?.let { obj.put("items", schemaToJson(it)) }
            schema.required?.let { obj.put("required", JSONArray(it)) }
            schema.enum?.let { obj.put("enum", JSONArray(it)) }
            schema.format?.let { obj.put("format", it) }
            schema.nullable?.let { obj.put("nullable", it) }
            schema.minimum?.let { obj.put("minimum", it) }
            schema.maximum?.let { obj.put("maximum", it) }
            schema.anyOf?.let { list ->
                val arr = JSONArray()
                list.forEach { arr.put(schemaToJson(it)) }
                obj.put("anyOf", arr)
            }
            return obj
        }

        private fun anyToJson(value: Any?): Any = when (value) {
            null -> JSONObject.NULL
            is JSONObject, is JSONArray, is String, is Number, is Boolean -> value
            is Map<*, *> -> JSONObject().apply {
                value.forEach { (k, v) -> if (k is String) put(k, anyToJson(v)) }
            }
            is Iterable<*> -> JSONArray().apply {
                value.forEach { put(anyToJson(it)) }
            }
            is Array<*> -> JSONArray().apply {
                value.forEach { put(anyToJson(it)) }
            }
            else -> value.toString()
        }
    }
}

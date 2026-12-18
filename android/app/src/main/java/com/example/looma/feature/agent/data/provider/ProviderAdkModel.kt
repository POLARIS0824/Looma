package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.data.parseJsonArguments
import com.example.looma.feature.agent.data.toJsonElement
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.LlmEvent
import com.example.looma.feature.agent.domain.LlmFinishReason
import com.example.looma.feature.agent.domain.LlmMessage
import com.example.looma.feature.agent.domain.LlmReasoningBlock
import com.example.looma.feature.agent.domain.LlmRole
import com.example.looma.feature.agent.domain.LlmToolCall
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.agent.domain.ToolSpec
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FinishReason
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class AgentModelBinding(
    val connection: ProviderConnection,
    val modelId: String,
    val effort: ThinkingEffort,
    val sessionId: String,
)

internal class ProviderAdkModel(
    private val client: KtorModelClient,
    private val binding: () -> AgentModelBinding?,
) : Model {
    override val name: String get() = binding()?.modelId ?: "looma"

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> = channelFlow {
        val current = binding() ?: throw ModelRequestException(AgentFailure.INVALID_CONFIGURATION)
        val systemInstruction = request.config?.systemInstruction
            ?.parts.orEmpty()
            .mapNotNull { it.text }
            .joinToString("\n\n")
            .takeIf { it.isNotBlank() }
        val messages = request.toLlmMessages()
        val tools = request.tools.values.mapNotNull { it.declaration()?.toToolSpec() }
        val text = StringBuilder()
        val thinking = StringBuilder()
        val toolCalls = mutableListOf<LlmToolCall>()
        var reasoning: List<LlmReasoningBlock> = emptyList()
        var finish: LlmFinishReason? = null
        var failure: AgentFailure? = null
        client.stream(
            connection = current.connection,
            modelId = current.modelId,
            messages = messages,
            systemInstruction = systemInstruction,
            tools = tools,
            maxOutputTokens = request.config?.maxOutputTokens,
            thinkingEffort = current.effort,
            sessionId = current.sessionId,
        ).collect { event ->
            when (event) {
                is LlmEvent.TextDelta -> {
                    text.append(event.text)
                    if (stream && event.text.isNotEmpty()) {
                        send(
                            LlmResponse(
                                content = Content(
                                    role = Role.MODEL,
                                    parts = listOf(Part(text = event.text)),
                                ),
                                partial = true,
                            ),
                        )
                    }
                }
                is LlmEvent.ThinkingDelta -> {
                    thinking.append(event.text)
                    if (stream && event.text.isNotEmpty()) {
                        send(
                            LlmResponse(
                                content = Content(
                                    role = Role.MODEL,
                                    parts = listOf(Part(text = event.text, thought = true)),
                                ),
                                partial = true,
                            ),
                        )
                    }
                }
                is LlmEvent.ToolCall -> toolCalls += event.call
                is LlmEvent.Finished -> {
                    finish = event.reason
                    reasoning = event.reasoningBlocks
                }
                is LlmEvent.Failed -> failure = event.failure
            }
        }
        failure?.let { throw ModelRequestException(it) }
        val parts = buildList {
            if (reasoning.isNotEmpty()) {
                reasoning.forEach { block ->
                    val redacted = block.redactedData
                    if (redacted != null) {
                        add(
                            Part(
                                text = redacted,
                                thought = true,
                                partMetadata = mapOf("redactedData" to redacted),
                            ),
                        )
                    } else {
                        add(
                            Part(
                                text = block.text,
                                thought = true,
                                thoughtSignature = block.signature
                                    ?.takeIf { it.isNotEmpty() }
                                    ?.toByteArray(Charsets.UTF_8),
                            ),
                        )
                    }
                }
            } else if (thinking.isNotBlank()) {
                add(Part(text = thinking.toString(), thought = true))
            }
            if (text.isNotEmpty()) add(Part(text = text.toString()))
            toolCalls.forEach { call ->
                val args = parseJsonArguments(call.argumentsJson).mapValues { it.value as Any }
                add(
                    Part(
                        functionCall = FunctionCall(
                            name = call.name,
                            args = args,
                            id = call.id.takeIf { it.isNotBlank() },
                        ),
                        thoughtSignature = call.thoughtSignature
                            ?.takeIf { it.isNotEmpty() }
                            ?.toByteArray(Charsets.UTF_8),
                    ),
                )
            }
        }
        val finishReason = when (finish) {
            LlmFinishReason.MAX_TOKENS -> FinishReason.MAX_TOKENS
            LlmFinishReason.SAFETY -> FinishReason.SAFETY
            LlmFinishReason.MALFORMED_FUNCTION_CALL -> FinishReason.MALFORMED_FUNCTION_CALL
            else -> FinishReason.STOP
        }
        send(
            LlmResponse(
                content = Content(role = Role.MODEL, parts = parts),
                finishReason = finishReason,
            ),
        )
    }
}

private fun LlmRequest.toLlmMessages(): List<LlmMessage> = buildList {
    contents.forEach { content ->
        when (content.role?.lowercase()) {
            "model", "assistant" -> {
                val text = StringBuilder()
                val calls = mutableListOf<LlmToolCall>()
                val reasoning = mutableListOf<LlmReasoningBlock>()
                content.parts.forEach { part ->
                    val call = part.functionCall
                    if (call != null) {
                        val args = call.args ?: emptyMap()
                        calls += LlmToolCall(
                            id = call.id.orEmpty(),
                            name = call.name.orEmpty(),
                            argumentsJson = args.toJsonElement().toString(),
                            thoughtSignature = part.thoughtSignature
                                ?.takeIf { it.isNotEmpty() }
                                ?.toString(Charsets.UTF_8),
                        )
                    } else if (part.thought == true) {
                        val redacted = part.partMetadata?.get("redactedData") as? String
                        if (redacted != null) {
                            reasoning += LlmReasoningBlock(redactedData = redacted)
                        } else {
                            reasoning += LlmReasoningBlock(
                                text = part.text.orEmpty(),
                                signature = part.thoughtSignature
                                    ?.takeIf { it.isNotEmpty() }
                                    ?.toString(Charsets.UTF_8),
                            )
                        }
                    } else {
                        part.text?.let { text.append(it) }
                    }
                }
                add(
                    LlmMessage(
                        role = LlmRole.MODEL,
                        content = text.toString(),
                        toolCalls = calls,
                        reasoning = reasoning,
                    ),
                )
            }
            "system" -> {
                val text = content.parts.mapNotNull { it.text }.joinToString("\n").trim()
                if (text.isNotEmpty()) add(LlmMessage(role = LlmRole.SYSTEM, content = text))
            }
            else -> {
                val text = StringBuilder()
                content.parts.forEach { part ->
                    val response = part.functionResponse
                    if (response != null) {
                        val result = response.response.toMap()
                        add(
                            LlmMessage(
                                role = LlmRole.TOOL,
                                content = result.toJsonElement().toString(),
                                toolCallId = response.id,
                                toolName = response.name,
                                isToolError = result["error"] != null,
                            ),
                        )
                    } else {
                        part.text?.let { text.append(it) }
                    }
                }
                if (text.isNotEmpty()) add(LlmMessage(role = LlmRole.USER, content = text.toString()))
            }
        }
    }
}

private fun FunctionDeclaration.toToolSpec(): ToolSpec = ToolSpec(
    name = name,
    description = description.orEmpty(),
    parametersSchemaJson = (
        parameters?.toJsonSchema() ?: buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject { })
        }
        ).toString(),
)

private fun Schema.toJsonSchema(): JsonObject = buildJsonObject {
    type?.let { put("type", it.jsonType()) }
    description?.takeIf { it.isNotBlank() }?.let { put("description", it) }
    properties?.let { props ->
        put(
            "properties",
            buildJsonObject {
                props.forEach { (key, schema) -> put(key, schema.toJsonSchema()) }
            },
        )
    }
    items?.let { put("items", it.toJsonSchema()) }
    required?.takeIf { it.isNotEmpty() }?.let { keys ->
        put(
            "required",
            buildJsonArray {
                keys.forEach { add(it) }
            },
        )
    }
    enum?.takeIf { it.isNotEmpty() }?.let { values ->
        put(
            "enum",
            buildJsonArray {
                values.forEach { add(it) }
            },
        )
    }
    minimum?.let { put("minimum", it) }
    maximum?.let { put("maximum", it) }
}

private fun Type.jsonType(): String = when (this) {
    Type.OBJECT -> "object"
    Type.ARRAY -> "array"
    Type.STRING -> "string"
    Type.INTEGER -> "integer"
    Type.NUMBER -> "number"
    Type.BOOLEAN -> "boolean"
    Type.NULL -> "null"
    Type.TYPE_UNSPECIFIED -> "object"
}

package com.example.looma.data.assistant.firebase

import com.example.looma.data.assistant.GeminiThinking
import com.example.looma.data.assistant.ThinkingCapabilities
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.ContextLimits
import com.example.looma.data.assistant.runtime.InferenceOrigin
import com.example.looma.data.assistant.runtime.InferenceTrace
import com.example.looma.data.assistant.runtime.LlmEvent
import com.example.looma.data.assistant.runtime.LlmFinishReason
import com.example.looma.data.assistant.runtime.LlmGenerateRequest
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import com.example.looma.data.assistant.runtime.LlmToolCall
import com.example.looma.data.assistant.tools.ToolSpec
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.json.JSONObject

@OptIn(PublicPreviewAPI::class)
internal class FirebaseCloudBackend : LlmRuntimeBackend {
    override val modelId: String = FirebaseHybridModelProvider.MODEL_ID
    override val sessionKey: String = "${FirebaseHybridModelProvider.MODEL_ID}:cloud"
    override val limits = ContextLimits(maxInputTokens = 32_768, maxOutputTokens = 8_192)
    override val supportsNativeToolCalling: Boolean = true

    private val modelCache = object : LinkedHashMap<ModelCacheKey, GenerativeModel>(MAX_CACHED_MODELS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ModelCacheKey, GenerativeModel>?): Boolean =
            size > MAX_CACHED_MODELS
    }

    override fun stream(request: LlmGenerateRequest): Flow<LlmEvent> = flow {
        emit(LlmEvent.Trace(InferenceTrace(InferenceOrigin.Cloud)))
        val model = model(
            ModelCacheKey(
                systemInstruction = request.systemInstruction?.takeIf { it.isNotBlank() },
                maxOutputTokens = request.maxOutputTokens,
                effort = request.thinkingEffort,
                tools = request.tools,
                responseMimeType = request.responseMimeType?.takeIf { it.isNotBlank() },
            ),
        )
        var lastFinishReason: LlmFinishReason? = null
        var sawToolCalls = false
        model.generateContentStream(request.messages.toContents()).collect { chunk ->
            val thinking = chunk.thoughtSummary.orEmpty()
            if (thinking.isNotEmpty()) emit(LlmEvent.ThinkingDelta(thinking))
            val text = chunk.text.orEmpty()
            if (text.isNotEmpty()) emit(LlmEvent.TextDelta(text))
            val toolCalls = chunk.functionCalls.map { call ->
                LlmToolCall(
                    id = call.id.orEmpty(),
                    name = call.name,
                    argumentsJson = JsonObject(call.args).toString(),
                    thoughtSignature = call.thoughtSignature,
                )
            }
            toolCalls.forEach { emit(LlmEvent.ToolCall(it)) }
            if (toolCalls.isNotEmpty()) sawToolCalls = true
            chunk.candidates.firstOrNull()?.finishReason
                ?.toLlmFinishReason(hasToolCalls = sawToolCalls)
                ?.let { lastFinishReason = it }
        }
        emit(LlmEvent.Finished(lastFinishReason))
    }.catch { error ->
        if (error is CancellationException) throw error
        emit(LlmEvent.Failed(error.toLlmError()))
    }.flowOn(Dispatchers.IO)

    private fun model(key: ModelCacheKey): GenerativeModel {
        synchronized(modelCache) { modelCache[key]?.let { return it } }
        val built = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = HybridRoutingPolicy.CLOUD_MODEL,
            generationConfig = generationConfig {
                temperature = 0.2f
                key.maxOutputTokens?.let { maxOutputTokens = it }
                key.responseMimeType?.let { responseMimeType = it }
                key.effort?.let { effort ->
                    val thinking = ThinkingCapabilities.geminiThinking(HybridRoutingPolicy.CLOUD_MODEL, effort)
                    thinkingConfig = thinkingConfig {
                        when (thinking) {
                            is GeminiThinking.Level -> {
                                thinkingLevel = when (thinking.level) {
                                    "LOW" -> ThinkingLevel.LOW
                                    "MEDIUM" -> ThinkingLevel.MEDIUM
                                    else -> ThinkingLevel.HIGH
                                }
                                includeThoughts = thinking.includeThoughts
                            }
                            GeminiThinking.ZeroBudget -> {
                                thinkingBudget = 0
                                includeThoughts = false
                            }
                        }
                    }
                }
            },
            tools = key.tools.takeIf { it.isNotEmpty() }?.let { specs ->
                listOf(Tool.functionDeclarations(specs.map { it.toFunctionDeclaration() }))
            },
            systemInstruction = key.systemInstruction?.let { content { text(it) } },
            onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_IN_CLOUD),
        )
        synchronized(modelCache) { modelCache[key] = built }
        return built
    }

    private fun List<LlmMessage>.toContents(): List<Content> {
        val contents = mutableListOf<Content>()
        var index = 0
        while (index < size) {
            val message = this[index]
            if (message.role == LlmRole.Tool && !message.toolName.isNullOrBlank()) {
                val responses = mutableListOf<LlmMessage>()
                while (index < size && this[index].role == LlmRole.Tool && !this[index].toolName.isNullOrBlank()) {
                    responses.add(this[index])
                    index++
                }
                contents.add(
                    content(role = "user") {
                        for (response in responses) {
                            part(
                                FunctionResponsePart(
                                    name = response.toolName.orEmpty(),
                                    response = buildJsonObject {
                                        put(if (response.isToolError) "error" else "result", JsonPrimitive(response.content))
                                    },
                                    id = response.toolCallId?.takeIf { it.isNotEmpty() },
                                ),
                            )
                        }
                    },
                )
                continue
            }
            contents.add(message.toContent())
            index++
        }
        return contents
    }

    private fun LlmMessage.toContent(): Content = when (role) {
        LlmRole.Model -> content(role = "model") {
            if (content.isNotEmpty() || toolCalls.isEmpty()) text(content)
            for (call in toolCalls) {
                part(
                    FunctionCallPart.createWithThinking(
                        call.name,
                        parseArgsJson(call.argumentsJson),
                        call.id.takeIf { it.isNotEmpty() },
                        false,
                        call.thoughtSignature,
                    ),
                )
            }
        }
        LlmRole.Tool -> content(role = "user") { text(content) }
        LlmRole.System, LlmRole.User -> content(role = "user") { text(content) }
    }

    private fun ToolSpec.toFunctionDeclaration(): FunctionDeclaration {
        val schema = runCatching { JSONObject(parametersSchemaJson) }.getOrNull() ?: JSONObject()
        val (properties, optional) = schema.toFirebaseProperties()
        return FunctionDeclaration(
            name = name,
            description = description,
            parameters = properties,
            optionalParameters = optional,
        )
    }

    private fun JSONObject.toFirebaseProperties(): Pair<Map<String, Schema>, List<String>> {
        val props = optJSONObject("properties") ?: JSONObject()
        val required = buildSet {
            optJSONArray("required")?.let { array ->
                for (i in 0 until array.length()) array.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
        val properties = LinkedHashMap<String, Schema>()
        val optional = ArrayList<String>()
        val keys = props.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val prop = props.optJSONObject(key) ?: continue
            properties[key] = prop.toFirebaseSchema()
            if (key !in required) optional.add(key)
        }
        return properties to optional
    }

    private fun JSONObject.toFirebaseSchema(): Schema {
        val description = optString("description").takeIf { it.isNotEmpty() }
        return when (optString("type").lowercase()) {
            "integer" -> Schema.integer(description = description)
            "number" -> Schema.double(description = description)
            "boolean" -> Schema.boolean(description = description)
            "array" -> Schema.array(
                items = optJSONObject("items")?.toFirebaseSchema() ?: Schema.string(),
                description = description,
            )
            "object" -> {
                val (properties, optional) = toFirebaseProperties()
                Schema.obj(properties = properties, optionalProperties = optional, description = description)
            }
            else -> {
                val values = buildList {
                    optJSONArray("enum")?.let { array ->
                        for (i in 0 until array.length()) array.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
                if (values.isNotEmpty()) {
                    Schema.enumeration(values = values, description = description)
                } else {
                    Schema.string(description = description)
                }
            }
        }
    }

    private fun parseArgsJson(argumentsJson: String): Map<String, JsonElement> {
        if (argumentsJson.isBlank()) return emptyMap()
        return runCatching {
            (Json.parseToJsonElement(argumentsJson) as? JsonObject)?.toMap() ?: emptyMap()
        }.getOrDefault(emptyMap())
    }

    private fun FinishReason.toLlmFinishReason(hasToolCalls: Boolean): LlmFinishReason = when {
        hasToolCalls && this == FinishReason.STOP -> LlmFinishReason.TOOL_CALLS
        this == FinishReason.STOP -> LlmFinishReason.STOP
        this == FinishReason.MAX_TOKENS -> LlmFinishReason.MAX_TOKENS
        this == FinishReason.SAFETY ||
            this == FinishReason.RECITATION ||
            this == FinishReason.BLOCKLIST ||
            this == FinishReason.PROHIBITED_CONTENT ||
            this == FinishReason.SPII -> LlmFinishReason.SAFETY
        this == FinishReason.MALFORMED_FUNCTION_CALL -> LlmFinishReason.MALFORMED_FUNCTION_CALL
        else -> LlmFinishReason.OTHER
    }

    private data class ModelCacheKey(
        val systemInstruction: String?,
        val maxOutputTokens: Int?,
        val effort: ThinkingEffort?,
        val tools: List<ToolSpec>,
        val responseMimeType: String?,
    )

    private companion object {
        const val MAX_CACHED_MODELS = 8
    }
}

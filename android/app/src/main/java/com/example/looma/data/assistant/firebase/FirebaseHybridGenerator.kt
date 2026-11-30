package com.example.looma.data.assistant.firebase

import com.example.looma.data.assistant.GenerationError
import com.example.looma.data.assistant.GenerationMeta
import com.example.looma.data.assistant.GeminiThinking
import com.example.looma.data.assistant.InferenceOrigin
import com.example.looma.data.assistant.InferenceRoute
import com.example.looma.data.assistant.ThinkingCapabilities
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmFinishReason
import com.example.looma.data.assistant.runtime.LlmGenerateRequest
import com.example.looma.data.assistant.runtime.LlmGenerateResponse
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmResult
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import com.example.looma.data.assistant.runtime.LlmStreamChunk
import com.example.looma.data.assistant.runtime.LlmToolCall
import com.example.looma.data.assistant.toLlmError
import com.example.looma.data.assistant.toLlmMetadata
import com.example.looma.data.assistant.tools.ToolSpec
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.InferenceSource
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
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
internal class FirebaseHybridGenerator(
    private val route: InferenceRoute = InferenceRoute.PreferCloud,
    private val isOnDeviceReady: suspend () -> Boolean = { true },
) : LlmRuntimeBackend {
    override val modelId: String = FirebaseHybridModelProvider.MODEL_ID
    override val sessionKey: String = "${FirebaseHybridModelProvider.MODEL_ID}:${route.name}"
    override val contextBudgetChars: Int = HybridRoutingPolicy.contextBudgetFor(route, multiStep = false)
    override val maxContextTokens: Int =
        if (route == InferenceRoute.CloudOnly || route == InferenceRoute.PreferCloud) 32_768 else 4_000
    override val supportsStatefulSession: Boolean = false
    override val supportsNativeToolCalling: Boolean get() = route != InferenceRoute.OnDeviceOnly

    private val modelCache = object : LinkedHashMap<ModelCacheKey, GenerativeModel>(MAX_CACHED_MODELS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ModelCacheKey, GenerativeModel>?): Boolean {
            return size > MAX_CACHED_MODELS
        }
    }

    override suspend fun generate(request: LlmGenerateRequest): LlmResult<LlmGenerateResponse> {
        val totalChars = request.messages.sumOf { it.content.length } + request.systemInstruction.orEmpty().length
        val multiStep = request.messages.size > 1
        val hasTools = request.tools.isNotEmpty()
        val onDeviceReady = if (route == InferenceRoute.PreferOnDevice) isOnDeviceReady() else true
        val effectiveRoute = HybridRoutingPolicy.resolveEffectiveRoute(
            requested = route,
            multiStep = multiStep,
            promptChars = totalChars,
            onDeviceReady = onDeviceReady,
            hasTools = hasTools,
        )
        return try {
            val model = getOrBuildModel(
                instruction = request.systemInstruction,
                route = effectiveRoute,
                maxOutputTokens = request.maxOutputTokens,
                effort = request.thinkingEffort,
                tools = request.tools,
                responseMimeType = request.responseMimeType,
            )
            val contents = request.messages.toContents()
            val response = model.generateContent(contents)
            val actualOrigin = response.inferenceSource.toOrigin(defaultOriginFor(effectiveRoute))
            val (fallbackUsed, fallbackReason) = HybridRoutingPolicy.evaluateFallback(
                requested = route,
                effective = effectiveRoute,
                actualOrigin = actualOrigin,
                multiStep = multiStep,
                promptChars = totalChars,
                onDeviceReady = onDeviceReady,
                hasTools = hasTools,
            )
            val toolCalls = response.functionCalls.toLlmToolCalls()
            val finishReason = response.candidates.firstOrNull()?.finishReason
                ?.toLlmFinishReason(hasToolCalls = toolCalls.isNotEmpty())
                ?: if (toolCalls.isNotEmpty()) LlmFinishReason.TOOL_CALLS else null
            LlmResult.Success(
                value = LlmGenerateResponse(
                    text = response.text.orEmpty(),
                    thinking = response.thoughtSummary.orEmpty(),
                    toolCalls = toolCalls,
                    finishReason = finishReason,
                ),
                metadata = GenerationMeta(
                    origin = actualOrigin,
                    fallbackUsed = fallbackUsed,
                    fallbackReason = fallbackReason,
                ).toLlmMetadata(),
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            LlmResult.Failure(mapError(error).toLlmError())
        }
    }

    override fun generateStream(request: LlmGenerateRequest): Flow<LlmResult<LlmStreamChunk>> = flow<LlmResult<LlmStreamChunk>> {
        val totalChars = request.messages.sumOf { it.content.length } + request.systemInstruction.orEmpty().length
        val multiStep = request.messages.size > 1
        val hasTools = request.tools.isNotEmpty()
        val onDeviceReady = if (route == InferenceRoute.PreferOnDevice) isOnDeviceReady() else true
        val effectiveRoute = HybridRoutingPolicy.resolveEffectiveRoute(
            requested = route,
            multiStep = multiStep,
            promptChars = totalChars,
            onDeviceReady = onDeviceReady,
            hasTools = hasTools,
        )
        val model = getOrBuildModel(
            instruction = request.systemInstruction,
            route = effectiveRoute,
            maxOutputTokens = request.maxOutputTokens,
            effort = request.thinkingEffort,
            tools = request.tools,
            responseMimeType = request.responseMimeType,
        )
        val contents = request.messages.toContents()
        val defaultOrigin = defaultOriginFor(effectiveRoute)
        val (initialFallbackUsed, initialFallbackReason) = HybridRoutingPolicy.evaluateFallback(
            requested = route,
            effective = effectiveRoute,
            actualOrigin = defaultOrigin,
            multiStep = multiStep,
            promptChars = totalChars,
            onDeviceReady = onDeviceReady,
            hasTools = hasTools,
        )
        var lastMeta = GenerationMeta(
            origin = defaultOrigin,
            fallbackUsed = initialFallbackUsed,
            fallbackReason = initialFallbackReason,
        ).toLlmMetadata()
        var lastFinishReason: LlmFinishReason? = null
        model.generateContentStream(contents).collect { chunk ->
            val actualOrigin = chunk.inferenceSource.toOrigin(defaultOrigin)
            val (fallbackUsed, fallbackReason) = HybridRoutingPolicy.evaluateFallback(
                requested = route,
                effective = effectiveRoute,
                actualOrigin = actualOrigin,
                multiStep = multiStep,
                promptChars = totalChars,
                onDeviceReady = onDeviceReady,
                hasTools = hasTools,
            )
            lastMeta = GenerationMeta(
                origin = actualOrigin,
                fallbackUsed = fallbackUsed,
                fallbackReason = fallbackReason,
            ).toLlmMetadata()
            val text = chunk.text.orEmpty()
            val thinking = chunk.thoughtSummary.orEmpty()
            val toolCalls = chunk.functionCalls.toLlmToolCalls()
            val finishReason = chunk.candidates.firstOrNull()?.finishReason
                ?.toLlmFinishReason(hasToolCalls = toolCalls.isNotEmpty())
            if (finishReason != null) {
                lastFinishReason = finishReason
            }
            if (text.isNotEmpty() || thinking.isNotEmpty() || toolCalls.isNotEmpty() || finishReason != null) {
                emit(
                    LlmResult.Success(
                        LlmStreamChunk(
                            text = text,
                            thinking = thinking,
                            toolCalls = toolCalls,
                            finishReason = finishReason,
                            done = false,
                        ),
                        lastMeta,
                    )
                )
            }
        }
        emit(LlmResult.Success(LlmStreamChunk(finishReason = lastFinishReason, done = true), lastMeta))
    }.catch { error ->
        if (error is CancellationException) throw error
        emit(LlmResult.Failure(mapError(error).toLlmError()))
    }.flowOn(Dispatchers.IO)

    private fun getOrBuildModel(
        instruction: String?,
        route: InferenceRoute,
        maxOutputTokens: Int?,
        effort: ThinkingEffort?,
        tools: List<ToolSpec>,
        responseMimeType: String?,
    ): GenerativeModel {
        val normalizedInstruction = instruction?.takeIf { it.isNotBlank() }
        val normalizedMimeType = responseMimeType?.takeIf { it.isNotBlank() }
        val key = ModelCacheKey(
            systemInstruction = normalizedInstruction,
            route = route,
            maxOutputTokens = maxOutputTokens,
            effort = effort,
            tools = tools,
            responseMimeType = normalizedMimeType,
        )
        synchronized(modelCache) {
            modelCache[key]?.let { return it }
        }
        val built = buildModel(
            instruction = normalizedInstruction,
            route = route,
            maxOutputTokens = maxOutputTokens,
            effort = effort,
            tools = tools,
            responseMimeType = normalizedMimeType,
        )
        synchronized(modelCache) {
            modelCache[key] = built
        }
        return built
    }

    private fun buildModel(
        instruction: String?,
        route: InferenceRoute,
        maxOutputTokens: Int?,
        effort: ThinkingEffort?,
        tools: List<ToolSpec>,
        responseMimeType: String?,
    ): GenerativeModel {
        val firebaseTools = tools.toFirebaseTools()
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = HybridRoutingPolicy.CLOUD_FALLBACK_MODEL,
            generationConfig = generationConfig {
                temperature = 0.2f
                if (maxOutputTokens != null) {
                    this.maxOutputTokens = maxOutputTokens
                }
                if (responseMimeType != null) {
                    this.responseMimeType = responseMimeType
                }
                if (effort != null) {
                    val thinking = ThinkingCapabilities.geminiThinking(HybridRoutingPolicy.CLOUD_FALLBACK_MODEL, effort)
                    thinkingConfig = thinkingConfig {
                        when (thinking) {
                            is GeminiThinking.Level -> {
                                thinkingLevel = thinking.level.toFirebaseThinkingLevel()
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
            tools = firebaseTools.ifEmpty { null },
            systemInstruction = instruction?.let {
                content { text(it) }
            },
            onDeviceConfig = OnDeviceConfig(
                mode = route.toInferenceMode(),
                temperature = 0.2f,
                maxOutputTokens = (maxOutputTokens ?: 256).coerceAtMost(256),
                enableThinking = effort?.let { it != ThinkingEffort.Off },
            ),
        )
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
                    content(role = "function") {
                        for (response in responses) {
                            val responseObj = buildJsonObject {
                                if (response.isToolError) {
                                    put("error", JsonPrimitive(response.content))
                                } else {
                                    put("result", JsonPrimitive(response.content))
                                }
                            }
                            part(
                                FunctionResponsePart(
                                    name = response.toolName.orEmpty(),
                                    response = responseObj,
                                    id = response.toolCallId?.takeIf { it.isNotEmpty() },
                                )
                            )
                        }
                    }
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
            if (content.isNotEmpty() || toolCalls.isEmpty()) {
                text(content)
            }
            for (call in toolCalls) {
                part(
                    FunctionCallPart.createWithThinking(
                        call.name,
                        parseArgsJson(call.argumentsJson),
                        call.id.takeIf { it.isNotEmpty() },
                        false,
                        call.thoughtSignature,
                    )
                )
            }
        }
        LlmRole.Tool -> content(role = "function") {
            text(content)
        }
        LlmRole.System, LlmRole.User -> content(role = "user") {
            text(content)
        }
    }

    private fun List<ToolSpec>.toFirebaseTools(): List<Tool> {
        if (isEmpty()) return emptyList()
        return listOf(Tool.functionDeclarations(map { it.toFunctionDeclaration() }))
    }

    private fun ToolSpec.toFunctionDeclaration(): FunctionDeclaration {
        val schemaObj = runCatching { JSONObject(parametersSchemaJson) }.getOrNull() ?: JSONObject()
        val propsObj = schemaObj.optJSONObject("properties") ?: JSONObject()
        val requiredSet = buildSet {
            val reqArray = schemaObj.optJSONArray("required")
            if (reqArray != null) {
                for (i in 0 until reqArray.length()) {
                    reqArray.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }
        val parameters = LinkedHashMap<String, Schema>()
        val optionalParameters = ArrayList<String>()
        val keys = propsObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val propObj = propsObj.optJSONObject(key) ?: continue
            parameters[key] = propObj.toFirebaseSchema()
            if (key !in requiredSet) {
                optionalParameters.add(key)
            }
        }
        return FunctionDeclaration(
            name = name,
            description = description,
            parameters = parameters,
            optionalParameters = optionalParameters,
        )
    }

    private fun JSONObject.toFirebaseSchema(): Schema {
        val description = optString("description").takeIf { it.isNotEmpty() }
        return when (optString("type").lowercase()) {
            "integer" -> Schema.integer(description = description)
            "number" -> Schema.double(description = description)
            "boolean" -> Schema.boolean(description = description)
            "array" -> {
                val items = optJSONObject("items")?.toFirebaseSchema() ?: Schema.string()
                Schema.array(items = items, description = description)
            }
            "object" -> {
                val nestedProps = optJSONObject("properties") ?: JSONObject()
                val nestedMap = LinkedHashMap<String, Schema>()
                val nestedReq = buildSet {
                    val req = optJSONArray("required")
                    if (req != null) {
                        for (i in 0 until req.length()) {
                            req.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
                        }
                    }
                }
                val nestedOptional = ArrayList<String>()
                val keys = nestedProps.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val prop = nestedProps.optJSONObject(key) ?: continue
                    nestedMap[key] = prop.toFirebaseSchema()
                    if (key !in nestedReq) {
                        nestedOptional.add(key)
                    }
                }
                Schema.obj(
                    properties = nestedMap,
                    optionalProperties = nestedOptional,
                    description = description,
                )
            }
            else -> {
                val enumArr = optJSONArray("enum")
                if (enumArr != null && enumArr.length() > 0) {
                    val values = buildList {
                        for (i in 0 until enumArr.length()) {
                            enumArr.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
                        }
                    }
                    if (values.isNotEmpty()) {
                        Schema.enumeration(values = values, description = description)
                    } else {
                        Schema.string(description = description)
                    }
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

    private fun List<FunctionCallPart>.toLlmToolCalls(): List<LlmToolCall> = map { call ->
        LlmToolCall(
            id = call.id.orEmpty(),
            name = call.name,
            argumentsJson = JsonObject(call.args).toString(),
            thoughtSignature = call.thoughtSignature,
        )
    }

    private fun String.toFirebaseThinkingLevel(): ThinkingLevel = when (this) {
        "LOW" -> ThinkingLevel.LOW
        "MEDIUM" -> ThinkingLevel.MEDIUM
        else -> ThinkingLevel.HIGH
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

    private fun InferenceRoute.toInferenceMode(): InferenceMode = when (this) {
        InferenceRoute.PreferOnDevice -> InferenceMode.PREFER_ON_DEVICE
        InferenceRoute.OnDeviceOnly -> InferenceMode.ONLY_ON_DEVICE
        InferenceRoute.PreferCloud -> InferenceMode.PREFER_IN_CLOUD
        InferenceRoute.CloudOnly -> InferenceMode.ONLY_IN_CLOUD
    }

    private fun defaultOriginFor(route: InferenceRoute): InferenceOrigin = when (route) {
        InferenceRoute.PreferOnDevice, InferenceRoute.OnDeviceOnly -> InferenceOrigin.OnDevice
        InferenceRoute.PreferCloud, InferenceRoute.CloudOnly -> InferenceOrigin.Cloud
    }

    private fun mapError(error: Throwable): GenerationError {
        if (error is ResponseStoppedException) {
            val reason = error.response.candidates.firstOrNull()?.finishReason
            return when (reason) {
                FinishReason.MALFORMED_FUNCTION_CALL ->
                    GenerationError.Failed("Model produced a malformed tool call. Please try again.")
                FinishReason.MAX_TOKENS ->
                    GenerationError.Failed("Response stopped because the maximum token limit was reached.")
                FinishReason.SAFETY,
                FinishReason.RECITATION,
                FinishReason.BLOCKLIST,
                FinishReason.PROHIBITED_CONTENT,
                FinishReason.SPII ->
                    GenerationError.Failed("Response was blocked by safety filters ($reason).")
                else ->
                    GenerationError.Failed("Response stopped unexpectedly (${reason ?: "unknown"}).")
            }
        }
        val message = error.message.orEmpty()
        return when {
            error is QuotaExceededException -> GenerationError.QuotaExceeded
            error is UnknownHostException || error is ConnectException -> GenerationError.Offline
            error is IOException && message.contains("network", ignoreCase = true) -> GenerationError.Offline
            message.contains("app check", ignoreCase = true) ||
                message.contains("appcheck", ignoreCase = true) -> GenerationError.AppCheckFailed
            message.contains("quota", ignoreCase = true) ||
                message.contains("resource_exhausted", ignoreCase = true) -> GenerationError.QuotaExceeded
            message.contains("offline", ignoreCase = true) ||
                message.contains("unable to resolve host", ignoreCase = true) -> GenerationError.Offline
            message.contains("on-device", ignoreCase = true) ||
                message.contains("ondevice", ignoreCase = true) ||
                error is FirebaseAIException && message.contains("unavailable", ignoreCase = true) ->
                GenerationError.OnDeviceUnavailable
            else -> GenerationError.Failed(error.message)
        }
    }

    private data class ModelCacheKey(
        val systemInstruction: String?,
        val route: InferenceRoute,
        val maxOutputTokens: Int?,
        val effort: ThinkingEffort?,
        val tools: List<ToolSpec>,
        val responseMimeType: String?,
    )

    private companion object {
        const val MAX_CACHED_MODELS = 8
    }
}

@OptIn(PublicPreviewAPI::class)
internal fun InferenceSource?.toOrigin(defaultOrigin: InferenceOrigin): InferenceOrigin = when (this) {
    InferenceSource.ON_DEVICE -> InferenceOrigin.OnDevice
    InferenceSource.IN_CLOUD -> InferenceOrigin.Cloud
    else -> defaultOrigin
}

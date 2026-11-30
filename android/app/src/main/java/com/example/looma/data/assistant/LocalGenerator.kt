package com.example.looma.data.assistant

import android.content.Context
import android.net.Uri
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.LlmFinishReason
import com.example.looma.data.assistant.runtime.LlmGenerateRequest
import com.example.looma.data.assistant.runtime.LlmGenerateResponse
import com.example.looma.data.assistant.runtime.LlmMetadata
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmResult
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import com.example.looma.data.assistant.runtime.LlmStreamChunk
import com.example.looma.data.assistant.runtime.LlmToolCall
import com.example.looma.data.assistant.runtime.ThinkingStreamParser
import com.example.looma.data.assistant.tools.ToolSpec
import com.example.looma.data.inference.LocalModelSession
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.tool
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

internal class LocalGenerator(
    private val context: Context,
    private val session: LocalModelSession,
) : LlmRuntimeBackend, LlmBackendProvider {
    private val file = File(context.noBackupFilesDir, "answer-model.litertlm")
    private var engine: Engine? = null
    private var cachedConversation: Conversation? = null
    private var cachedSystemInstruction: String? = null
    private var cachedThinkingConfig: ThinkingConfig? = null
    private var cachedTools: List<ToolSpec> = emptyList()
    private var cachedMessageCount: Int = 0

    @Volatile
    private var activeConversation: Conversation? = null

    private val mutableModels = MutableStateFlow(currentModels())
    override val models: StateFlow<List<AnswerModel>> = mutableModels.asStateFlow()

    override val modelId: String = AnswerModels.LocalModel.id
    override val contextBudgetChars: Int = 3600
    override val maxContextTokens: Int = 4096
    override val supportsStatefulSession: Boolean = true
    override val supportsNativeToolCalling: Boolean = true

    private fun closeConversation() {
        val current = cachedConversation
        cachedConversation = null
        cachedSystemInstruction = null
        cachedThinkingConfig = null
        cachedTools = emptyList()
        cachedMessageCount = 0
        runCatching { current?.close() }
    }

    private fun closeEngine() {
        closeConversation()
        val current = engine
        engine = null
        current?.close()
    }

    val installed get() = file.isFile

    val installedBytes: Long get() = if (file.isFile) file.length() else 0L

    private fun currentModels(): List<AnswerModel> =
        if (installed) {
            val efforts = if (supportsThinking()) ThinkingEffort.entries else listOf(ThinkingEffort.Off)
            listOf(AnswerModels.LocalModel.copy(efforts = efforts))
        } else {
            emptyList()
        }

    private fun supportsThinking(): Boolean {
        if (!installed) return false
        return runCatching {
            ModelInfo.from(file.absolutePath).use { info ->
                (info as? ModelInfo.Llm)?.supportsThinking() ?: false
            }
        }.getOrDefault(false)
    }

    override fun refresh() {
        mutableModels.value = currentModels()
    }

    override fun backend(model: AnswerModel, route: InferenceRoute?): LlmRuntimeBackend? =
        if (model.id == AnswerModels.LocalModel.id && installed) this else null

    suspend fun install(uri: Uri) = withContext(Dispatchers.IO) {
        val stage = File.createTempFile("answer-import-", ".litertlm", file.parentFile)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
            input.use { source ->
                stage.outputStream().buffered().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            session.use(LocalModelSession.Model.Generation, null, ::closeEngine) {
                closeEngine()
                engine(stage).use { it.initialize() }
                coroutineContext.ensureActive()
                Files.move(stage.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                Unit
            }
            refresh()
        } finally {
            stage.delete()
        }
    }

    override suspend fun generate(request: LlmGenerateRequest): LlmResult<LlmGenerateResponse> {
        val text = StringBuilder()
        val thinking = StringBuilder()
        val toolCalls = mutableListOf<LlmToolCall>()
        var finishReason: LlmFinishReason? = null
        var lastMeta = localMetadata()
        var failure: LlmResult.Failure? = null
        generateStream(request).collect { outcome ->
            when (outcome) {
                is LlmResult.Success -> {
                    text.append(outcome.value.text)
                    thinking.append(outcome.value.thinking)
                    toolCalls.addAll(outcome.value.toolCalls)
                    outcome.value.finishReason?.let { finishReason = it }
                    lastMeta = outcome.metadata
                }
                is LlmResult.Failure -> failure = outcome
            }
        }
        return failure ?: LlmResult.Success(
            LlmGenerateResponse(
                text = text.toString().trim(),
                thinking = thinking.toString(),
                toolCalls = toolCalls,
                finishReason = finishReason,
            ),
            lastMeta,
        )
    }

    override fun generateStream(request: LlmGenerateRequest): Flow<LlmResult<LlmStreamChunk>> = flow {
        if (request.messages.isEmpty()) {
            emit(LlmResult.Failure(LlmError(LlmError.FAILED, "Empty messages")))
            return@flow
        }
        session.use(LocalModelSession.Model.Generation, IDLE_TIMEOUT_MS, ::closeEngine) {
            val active = ensureEngine()
            coroutineContext.ensureActive()
            val (conversation, payload) = acquireConversation(active, request)
            val total = StringBuilder()
            val thinkingParser = ThinkingStreamParser()
            val thinkingConfig = toLiteRtThinkingConfig(request.thinkingEffort)
            val extraContext = mapOf("enable_thinking" to thinkingConfig.enableThinking)
            var sawToolCalls = false
            activeConversation = conversation
            try {
                conversation.sendMessageAsync(
                    payload,
                    extraContext = extraContext,
                    thinkingConfig = thinkingConfig,
                ).collect { part ->
                    coroutineContext.ensureActive()
                    val channelThought = filterControlTokens(part.channels["thought"].orEmpty())
                    val rawText = filterControlTokens(part.contents.toString())
                    val (visibleText, inlineThinking) = if (rawText.isNotEmpty()) {
                        thinkingParser.feed(rawText)
                    } else {
                        "" to ""
                    }
                    val combinedThinking = channelThought + inlineThinking
                    val partToolCalls = part.toolCalls.map { tc ->
                        LlmToolCall(
                            name = tc.name,
                            argumentsJson = JSONObject(tc.arguments).toString(),
                        )
                    }
                    if (partToolCalls.isNotEmpty()) {
                        sawToolCalls = true
                    }
                    if (visibleText.isNotEmpty() || combinedThinking.isNotEmpty() || partToolCalls.isNotEmpty()) {
                        total.append(visibleText)
                        check(total.length <= MAX_OUTPUT_CHARS)
                        emit(
                            LlmResult.Success(
                                LlmStreamChunk(
                                    text = visibleText,
                                    thinking = combinedThinking,
                                    toolCalls = partToolCalls,
                                ),
                                localMetadata(),
                            ),
                        )
                    }
                }
                val (remText, remThinking) = thinkingParser.flush()
                if (remText.isNotEmpty() || remThinking.isNotEmpty()) {
                    total.append(remText)
                    check(total.length <= MAX_OUTPUT_CHARS)
                    emit(LlmResult.Success(LlmStreamChunk(text = remText, thinking = remThinking), localMetadata()))
                }
                if (!request.ephemeral) {
                    cachedMessageCount = request.messages.size + 1
                }
                val finishReason = if (sawToolCalls) LlmFinishReason.TOOL_CALLS else LlmFinishReason.STOP
                emit(LlmResult.Success(LlmStreamChunk(finishReason = finishReason, done = true), localMetadata()))
            } catch (error: Exception) {
                runCatching { conversation.cancelProcess() }.exceptionOrNull()?.let(error::addSuppressed)
                if (!request.ephemeral) closeConversation()
                throw error
            } finally {
                activeConversation = null
                if (request.ephemeral) {
                    runCatching { conversation.close() }
                }
            }
        }
    }.catch { error ->
        when (error) {
            is CancellationException -> throw error
            is Exception, is LinkageError -> emit(LlmResult.Failure(LlmError(LlmError.FAILED, error.message)))
            else -> throw error
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun resetSession() {
        withContext(Dispatchers.IO) {
            session.use(LocalModelSession.Model.Generation, IDLE_TIMEOUT_MS, ::closeEngine) {
                closeConversation()
            }
        }
    }

    override suspend fun stop() {
        activeConversation?.let { runCatching { it.cancelProcess() } }
    }

    private fun ensureEngine(): Engine =
        engine ?: engine(file).also {
            engine = it
            it.initialize()
        }

    private fun acquireConversation(active: Engine, request: LlmGenerateRequest): Pair<Conversation, Message> {
        val thinkingConfig = toLiteRtThinkingConfig(request.thinkingEffort)
        if (request.ephemeral) {
            return createConversation(active, request.systemInstruction, thinkingConfig, request.tools) to
                buildPayloadMessage(request.messages)
        }
        val existing = cachedConversation
        if (
            existing != null &&
            cachedSystemInstruction == request.systemInstruction &&
            cachedThinkingConfig == thinkingConfig &&
            cachedTools == request.tools &&
            cachedMessageCount > 0 &&
            request.messages.size > cachedMessageCount
        ) {
            return existing to buildPayloadMessage(request.messages.drop(cachedMessageCount))
        }
        closeConversation()
        val created = createConversation(active, request.systemInstruction, thinkingConfig, request.tools)
        cachedConversation = created
        cachedSystemInstruction = request.systemInstruction
        cachedThinkingConfig = thinkingConfig
        cachedTools = request.tools
        cachedMessageCount = 0
        return created to buildPayloadMessage(request.messages)
    }

    @OptIn(ExperimentalApi::class)
    private fun createConversation(
        active: Engine,
        systemInstruction: String?,
        thinkingConfig: ThinkingConfig,
        tools: List<ToolSpec>,
    ): Conversation {
        val instruction = systemInstruction?.takeIf { it.isNotBlank() }
        val toolProviders = tools.map { tool(ToolSpecAdapter(it)) }
        ExperimentalFlags.enableConversationConstrainedDecoding = toolProviders.isNotEmpty()
        val config = ConversationConfig(
            systemInstruction = instruction?.let { Contents.of(it) },
            tools = toolProviders,
            automaticToolCalling = false,
            thinkingConfig = thinkingConfig,
        )
        return active.createConversation(config)
    }

    private fun toLiteRtThinkingConfig(effort: ThinkingEffort?): ThinkingConfig {
        if (!supportsThinking()) {
            return ThinkingConfig(enableThinking = false)
        }
        return when (effort) {
            null, ThinkingEffort.Off -> ThinkingConfig(enableThinking = false)
            ThinkingEffort.Low -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 512)
            ThinkingEffort.Medium -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 1024)
            ThinkingEffort.High -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 2048)
        }
    }

    private fun buildPayloadMessage(messages: List<LlmMessage>): Message {
        if (messages.isNotEmpty() && messages.all { it.role == LlmRole.Tool }) {
            val responses = messages.map { msg ->
                Content.ToolResponse(msg.toolName.orEmpty(), formatToolResponsePayload(msg))
            }
            return Message.tool(Contents.of(responses))
        }
        return Message.user(Contents.of(Content.Text(formatMessages(messages))))
    }

    private fun formatToolResponsePayload(message: LlmMessage): String {
        val trimmed = message.content.trim()
        if (trimmed.startsWith("{") && runCatching { JSONObject(trimmed) }.isSuccess) {
            return trimmed
        }
        return JSONObject()
            .put(if (message.isToolError) "error" else "result", message.content)
            .toString()
    }

    private fun formatMessages(messages: List<LlmMessage>): String {
        if (messages.size == 1 && messages[0].role == LlmRole.User) {
            return messages[0].content
        }
        return messages.joinToString("\n\n") { message ->
            when (message.role) {
                LlmRole.System -> "System: ${message.content}"
                LlmRole.User -> "User: ${message.content}"
                LlmRole.Model -> {
                    val callsSummary = if (message.toolCalls.isEmpty()) {
                        ""
                    } else {
                        message.toolCalls.joinToString(" ") { "[tool_call:${it.name}(${it.argumentsJson})]" }
                    }
                    "Assistant: ${listOf(message.content, callsSummary).filter { it.isNotBlank() }.joinToString(" ")}"
                }
                LlmRole.Tool -> "Tool(${message.toolName.orEmpty()}): ${message.content}"
            }
        }
    }

    private class ToolSpecAdapter(private val spec: ToolSpec) : OpenApiTool {
        override fun getToolDescriptionJsonString(): String =
            JSONObject()
                .put("name", spec.name)
                .put("description", spec.description)
                .put(
                    "parameters",
                    runCatching { JSONObject(spec.parametersSchemaJson) }
                        .getOrElse { JSONObject(ToolSpec.DEFAULT_PARAMETERS_SCHEMA_JSON) },
                )
                .toString()

        override fun execute(paramsJsonString: String): String = "{}"
    }

    private fun engine(model: File) = Engine(EngineConfig(
        modelPath = model.absolutePath,
        backend = Backend.CPU(),
        maxNumTokens = maxContextTokens,
        cacheDir = context.cacheDir.absolutePath,
    ))

    private fun localMetadata(): LlmMetadata = GenerationMeta(InferenceOrigin.LocalFile).toLlmMetadata()

    private fun filterControlTokens(text: String): String = text.replace(CTRL_TOKEN_REGEX, "")

    private companion object {
        const val IDLE_TIMEOUT_MS = 30_000L
        const val MAX_OUTPUT_CHARS = 12_000
        val CTRL_TOKEN_REGEX = Regex("<ctrl[^>]*>")
    }
}

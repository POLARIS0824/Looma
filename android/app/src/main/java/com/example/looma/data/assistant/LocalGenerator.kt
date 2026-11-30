package com.example.looma.data.assistant

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.edit
import com.example.looma.data.assistant.local.InstalledLocalModel
import com.example.looma.data.assistant.local.LocalModelRepository
import com.example.looma.data.assistant.runtime.ContextLimits
import com.example.looma.data.assistant.runtime.InferenceOrigin
import com.example.looma.data.assistant.runtime.InferenceTrace
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.LlmEvent
import com.example.looma.data.assistant.runtime.LlmFinishReason
import com.example.looma.data.assistant.runtime.LlmGenerateRequest
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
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
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class LocalGenerator(
    private val context: Context,
    private val session: LocalModelSession,
    private val repository: LocalModelRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : LlmBackendProvider {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val thinkingSupport = ConcurrentHashMap<String, Boolean>()
    private val backends = ConcurrentHashMap<String, LocalBackend>()

    private var engine: Engine? = null
    private var engineFile: File? = null
    private var engineOnGpu = false
    private var cachedConversation: Conversation? = null
    private var cachedKey: ConversationKey? = null
    private var cachedMessageCount = 0

    @Volatile
    private var activeConversation: Conversation? = null

    override val models: StateFlow<List<AnswerModel>> = repository.installed
        .map { list -> list.map(::answerModel) }
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun refresh() = repository.changed()

    override fun backend(model: AnswerModel): LlmRuntimeBackend? {
        val installed = repository.installed.value.firstOrNull { it.id == model.id } ?: return null
        return backends.compute(model.id) { _, existing ->
            existing?.takeIf { it.file == installed.file } ?: LocalBackend(model.id, installed.file)
        }
    }

    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        val stage = repository.stagingFile()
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
                Engine(engineConfig(stage, Backend.CPU())).use { it.initialize() }
                coroutineContext.ensureActive()
                Files.move(
                    stage.toPath(),
                    repository.importedFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                thinkingSupport.remove(repository.importedFile.absolutePath)
                Unit
            }
            repository.changed()
        } finally {
            stage.delete()
        }
    }

    suspend fun releaseIfUsing(file: File) {
        if (engineFile == file) session.release(LocalModelSession.Model.Generation)
    }

    private fun answerModel(installed: InstalledLocalModel): AnswerModel {
        val thinking = installed.spec?.supportsThinking ?: supportsThinking(installed.file)
        return AnswerModel(
            id = installed.id,
            source = ModelSource.Local,
            efforts = if (thinking) ThinkingEffort.entries else listOf(ThinkingEffort.Off),
            defaultEffort = ThinkingEffort.Off,
            displayName = installed.name,
        )
    }

    private fun supportsThinking(file: File): Boolean = thinkingSupport.getOrPut(file.absolutePath) {
        runCatching {
            ModelInfo.from(file.absolutePath).use { info -> (info as? ModelInfo.Llm)?.supportsThinking() ?: false }
        }.getOrDefault(false)
    }

    private fun closeConversation() {
        val current = cachedConversation
        cachedConversation = null
        cachedKey = null
        cachedMessageCount = 0
        runCatching { current?.close() }
    }

    private fun closeEngine() {
        closeConversation()
        val current = engine
        engine = null
        engineFile = null
        engineOnGpu = false
        current?.close()
    }

    private fun ensureEngine(file: File): Engine {
        engine?.takeIf { engineFile == file }?.let { return it }
        closeEngine()
        val gpu = if (!preferences.getBoolean(gpuKey(file), false)) {
            initializedEngine(file, Backend.GPU()) ?: run {
                markGpuFailed(file)
                null
            }
        } else {
            null
        }
        val created = gpu ?: Engine(engineConfig(file, Backend.CPU())).also { it.initialize() }
        engine = created
        engineFile = file
        engineOnGpu = gpu != null
        return created
    }

    private fun gpuKey(file: File) = "$KEY_GPU_FAILED${file.name}:${file.length()}"

    private fun markGpuFailed(file: File) {
        preferences.edit { putBoolean(gpuKey(file), true) }
    }

    private fun initializedEngine(file: File, backend: Backend): Engine? {
        val candidate = Engine(engineConfig(file, backend))
        return try {
            candidate.initialize()
            candidate
        } catch (error: Exception) {
            Log.w(TAG, "Backend $backend unavailable, falling back", error)
            runCatching { candidate.close() }
            null
        }
    }

    private fun engineConfig(file: File, backend: Backend) = EngineConfig(
        modelPath = file.absolutePath,
        backend = backend,
        maxNumTokens = MAX_CONTEXT_TOKENS,
        cacheDir = context.cacheDir.absolutePath,
    )

    private fun streamWith(file: File, request: LlmGenerateRequest): Flow<LlmEvent> = flow {
        if (request.messages.isEmpty()) {
            emit(LlmEvent.Failed(LlmError.Failed("Empty messages")))
            return@flow
        }
        emit(LlmEvent.Trace(InferenceTrace(InferenceOrigin.LocalFile)))
        session.use(LocalModelSession.Model.Generation, IDLE_TIMEOUT_MS, ::closeEngine) {
            var canRetryOnCpu = true
            while (true) {
                val active = ensureEngine(file)
                coroutineContext.ensureActive()
                val thinkingConfig = thinkingConfig(file, request.thinkingEffort)
                val (conversation, payload) = acquireConversation(active, request, thinkingConfig)
                val total = StringBuilder()
                val thinkingParser = ThinkingStreamParser()
                var sawToolCalls = false
                var emitted = false
                var gpuFailure: Exception? = null
                activeConversation = conversation
                try {
                    conversation.sendMessageAsync(
                        payload,
                        extraContext = mapOf("enable_thinking" to thinkingConfig.enableThinking),
                        thinkingConfig = thinkingConfig,
                    ).collect { part ->
                        coroutineContext.ensureActive()
                        val channelThought = filterControlTokens(part.channels["thought"].orEmpty())
                        val rawText = filterControlTokens(part.contents.toString())
                        val (visibleText, inlineThinking) = if (rawText.isNotEmpty()) thinkingParser.feed(rawText) else "" to ""
                        val thinking = channelThought + inlineThinking
                        if (thinking.isNotEmpty() || visibleText.isNotEmpty() || part.toolCalls.isNotEmpty()) emitted = true
                        if (thinking.isNotEmpty()) emit(LlmEvent.ThinkingDelta(thinking))
                        if (visibleText.isNotEmpty()) {
                            total.append(visibleText)
                            emit(LlmEvent.TextDelta(visibleText))
                        }
                        part.toolCalls.forEach { call ->
                            sawToolCalls = true
                            emit(LlmEvent.ToolCall(LlmToolCall(name = call.name, argumentsJson = JSONObject(call.arguments).toString())))
                        }
                        if (total.length > MAX_OUTPUT_CHARS) throw OutputLimitReached()
                    }
                    val (remText, remThinking) = thinkingParser.flush()
                    if (remThinking.isNotEmpty()) emit(LlmEvent.ThinkingDelta(remThinking))
                    if (remText.isNotEmpty()) emit(LlmEvent.TextDelta(remText))
                    if (!request.ephemeral) cachedMessageCount = request.messages.size + 1
                    emit(LlmEvent.Finished(if (sawToolCalls) LlmFinishReason.TOOL_CALLS else LlmFinishReason.STOP))
                } catch (_: OutputLimitReached) {
                    runCatching { conversation.cancelProcess() }
                    if (!request.ephemeral) closeConversation()
                    emit(LlmEvent.Finished(LlmFinishReason.MAX_TOKENS))
                } catch (error: Exception) {
                    runCatching { conversation.cancelProcess() }.exceptionOrNull()?.let(error::addSuppressed)
                    if (!request.ephemeral) closeConversation()
                    if (engineOnGpu && canRetryOnCpu && !emitted) gpuFailure = error else throw error
                } finally {
                    activeConversation = null
                    if (request.ephemeral) runCatching { conversation.close() }
                }
                if (gpuFailure == null) break
                Log.w(TAG, "GPU inference failed, retrying on CPU", gpuFailure)
                markGpuFailed(file)
                closeEngine()
                canRetryOnCpu = false
            }
        }
    }.catch { error ->
        when (error) {
            is CancellationException -> throw error
            is Exception, is LinkageError -> emit(LlmEvent.Failed(LlmError.Failed(error.message)))
            else -> throw error
        }
    }.flowOn(Dispatchers.IO)

    private fun acquireConversation(
        active: Engine,
        request: LlmGenerateRequest,
        thinkingConfig: ThinkingConfig,
    ): Pair<Conversation, Message> {
        if (request.ephemeral) {
            return createConversation(active, request.systemInstruction, thinkingConfig, request.tools) to
                buildPayloadMessage(request.messages)
        }
        val key = ConversationKey(request.systemInstruction, thinkingConfig, request.tools)
        val existing = cachedConversation
        if (existing != null && cachedKey == key && cachedMessageCount > 0 && request.messages.size > cachedMessageCount) {
            return existing to buildPayloadMessage(request.messages.drop(cachedMessageCount))
        }
        closeConversation()
        val created = createConversation(active, request.systemInstruction, thinkingConfig, request.tools)
        cachedConversation = created
        cachedKey = key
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
        val toolProviders = tools.map { tool(ToolSpecAdapter(it)) }
        ExperimentalFlags.enableConversationConstrainedDecoding = toolProviders.isNotEmpty()
        return active.createConversation(
            ConversationConfig(
                systemInstruction = systemInstruction?.takeIf { it.isNotBlank() }?.let { Contents.of(it) },
                tools = toolProviders,
                automaticToolCalling = false,
                thinkingConfig = thinkingConfig,
            ),
        )
    }

    private fun thinkingConfig(file: File, effort: ThinkingEffort?): ThinkingConfig {
        if (!supportsThinking(file)) return ThinkingConfig(enableThinking = false)
        return when (effort) {
            null, ThinkingEffort.Off -> ThinkingConfig(enableThinking = false)
            ThinkingEffort.Low -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 512)
            ThinkingEffort.Medium -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 1024)
            ThinkingEffort.High -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 2048)
        }
    }

    private fun buildPayloadMessage(messages: List<LlmMessage>): Message {
        if (messages.isNotEmpty() && messages.all { it.role == LlmRole.Tool }) {
            return Message.tool(
                Contents.of(messages.map { Content.ToolResponse(it.toolName.orEmpty(), formatToolResponsePayload(it)) }),
            )
        }
        return Message.user(Contents.of(Content.Text(formatMessages(messages))))
    }

    private fun formatToolResponsePayload(message: LlmMessage): String {
        val trimmed = message.content.trim()
        if (trimmed.startsWith("{") && runCatching { JSONObject(trimmed) }.isSuccess) return trimmed
        return JSONObject().put(if (message.isToolError) "error" else "result", message.content).toString()
    }

    private fun formatMessages(messages: List<LlmMessage>): String {
        if (messages.size == 1 && messages[0].role == LlmRole.User) return messages[0].content
        return messages.joinToString("\n\n") { message ->
            when (message.role) {
                LlmRole.System -> "System: ${message.content}"
                LlmRole.User -> "User: ${message.content}"
                LlmRole.Model -> {
                    val calls = message.toolCalls.joinToString(" ") { "[tool_call:${it.name}(${it.argumentsJson})]" }
                    "Assistant: ${listOf(message.content, calls).filter { it.isNotBlank() }.joinToString(" ")}"
                }
                LlmRole.Tool -> "Tool(${message.toolName.orEmpty()}): ${message.content}"
            }
        }
    }

    private fun filterControlTokens(text: String): String = text.replace(CTRL_TOKEN_REGEX, "")

    private inner class LocalBackend(override val modelId: String, val file: File) : LlmRuntimeBackend {
        override val limits = ContextLimits(maxInputTokens = MAX_CONTEXT_TOKENS, maxOutputTokens = 1024)
        override val supportsNativeToolCalling: Boolean = true

        override fun stream(request: LlmGenerateRequest): Flow<LlmEvent> = streamWith(file, request)

        override suspend fun <T> withTurn(block: suspend () -> T): T = session.leaseGeneration(block)

        override suspend fun resetSession() {
            withContext(Dispatchers.IO) {
                session.use(LocalModelSession.Model.Generation, IDLE_TIMEOUT_MS, ::closeEngine) { closeConversation() }
            }
        }

        override suspend fun stop() {
            activeConversation?.let { runCatching { it.cancelProcess() } }
        }
    }

    private data class ConversationKey(
        val systemInstruction: String?,
        val thinkingConfig: ThinkingConfig,
        val tools: List<ToolSpec>,
    )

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

    private class OutputLimitReached : Exception()

    private companion object {
        const val TAG = "LocalGenerator"
        const val PREFERENCES = "local_generation"
        const val KEY_GPU_FAILED = "gpu_failed:"
        const val MAX_CONTEXT_TOKENS = 4096
        const val IDLE_TIMEOUT_MS = 30_000L
        const val MAX_OUTPUT_CHARS = 12_000
        val CTRL_TOKEN_REGEX = Regex("<ctrl[^>]*>")
    }
}

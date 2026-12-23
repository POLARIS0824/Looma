package com.example.looma.feature.agent.data.local

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.edit
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ThinkingEffort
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
import com.google.ai.edge.litertlm.Role
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.ToolCall
import com.google.ai.edge.litertlm.tool
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

internal data class LocalInferenceMessage(
    val role: Role,
    val text: String = "",
    val toolCalls: List<LocalInferenceToolCall> = emptyList(),
    val toolResponses: List<Pair<String, String>> = emptyList(),
)

internal data class LocalInferenceToolCall(
    val name: String,
    val arguments: Map<String, Any?>,
)

internal data class LocalInferenceChunk(
    val text: String = "",
    val thought: String = "",
    val toolCalls: List<LocalInferenceToolCall> = emptyList(),
)

internal data class LocalInferenceRequest(
    val modelId: String,
    val effort: ThinkingEffort,
    val systemInstruction: String?,
    val history: List<LocalInferenceMessage>,
    val lastMessage: LocalInferenceMessage,
    val toolDescriptions: List<String>,
)

internal interface LocalInferenceRuntime {
    fun stream(request: LocalInferenceRequest): Flow<LocalInferenceChunk>

    fun cancelActive()

    suspend fun resetConversation()

    fun supportsThinking(modelId: String): Boolean
}

internal class LocalModelEngineManager(
    private val context: Context,
    private val session: LocalModelSession,
    private val repository: LocalModelRepository,
) : LocalInferenceRuntime {
    private val preferences by lazy { context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE) }
    private val thinkingSupport = ConcurrentHashMap<String, Boolean>()

    private var engine: Engine? = null
    private var engineFile: File? = null
    private var engineOnGpu = false
    private var cachedConversation: Conversation? = null
    private var cachedKey: ConversationCacheKey? = null
    private var cachedHistory: List<LocalInferenceMessage> = emptyList()

    @Volatile
    private var activeConversation: Conversation? = null

    suspend fun importFromUri(uri: Uri) = withContext(Dispatchers.IO) {
        val stage = repository.stagingFile()
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open URI")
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

    suspend fun releaseIfUsing(file: File?) {
        if (file != null && engineFile == file) {
            session.release(LocalModelSession.Model.Generation)
        }
    }

    suspend fun <T> withGenerationLease(block: suspend () -> T): T = session.leaseGeneration(block)

    override fun supportsThinking(modelId: String): Boolean {
        val installed = repository.installedById(modelId) ?: return false
        return supportsThinking(installed)
    }

    fun supportsThinking(installed: InstalledLocalModel): Boolean {
        installed.spec?.supportsThinking?.let { return it }
        return supportsThinkingFile(installed.file)
    }

    override fun cancelActive() {
        activeConversation?.let { runCatching { it.cancelProcess() } }
    }

    override suspend fun resetConversation() {
        withContext(Dispatchers.IO) {
            session.use(LocalModelSession.Model.Generation, IDLE_TIMEOUT_MS, ::closeEngine) {
                closeConversation()
            }
        }
    }

    override fun stream(request: LocalInferenceRequest): Flow<LocalInferenceChunk> = flow {
        val installed = repository.installedById(request.modelId)
            ?: throw ModelRequestException(AgentFailure.MODEL_NOT_INSTALLED)
        val file = installed.file
        if (!file.isFile) {
            throw ModelRequestException(AgentFailure.MODEL_NOT_INSTALLED)
        }
        val thinkingConfig = thinkingConfig(installed, request.effort)
        session.use(LocalModelSession.Model.Generation, IDLE_TIMEOUT_MS, ::closeEngine) {
            var canRetryOnCpu = true
            while (true) {
                val active = ensureEngine(file)
                coroutineContext.ensureActive()
                val conversation = acquireConversation(active, request, thinkingConfig)
                val payload = request.lastMessage.toNativeMessage()
                var emitted = false
                var gpuFailure: Exception? = null
                val assistantText = StringBuilder()
                val assistantToolCalls = mutableListOf<LocalInferenceToolCall>()
                activeConversation = conversation
                try {
                    conversation.sendMessageAsync(
                        payload,
                        extraContext = mapOf("enable_thinking" to thinkingConfig.enableThinking),
                        thinkingConfig = thinkingConfig,
                    ).collect { part ->
                        coroutineContext.ensureActive()
                        val thought = part.channels["thought"].orEmpty()
                        val text = extractTextContent(part)
                        val calls = part.toolCalls.map { call ->
                            LocalInferenceToolCall(name = call.name, arguments = call.arguments)
                        }
                        if (thought.isNotEmpty() || text.isNotEmpty() || calls.isNotEmpty()) {
                            emitted = true
                            if (text.isNotEmpty()) assistantText.append(text)
                            if (calls.isNotEmpty()) assistantToolCalls.addAll(calls)
                            emit(LocalInferenceChunk(text = text, thought = thought, toolCalls = calls))
                        }
                    }
                    val committedAssistant = LocalInferenceMessage(
                        role = Role.MODEL,
                        text = assistantText.toString(),
                        toolCalls = assistantToolCalls,
                    )
                    cachedHistory = request.history + request.lastMessage + committedAssistant
                } catch (cancel: CancellationException) {
                    runCatching { conversation.cancelProcess() }
                    closeConversation()
                    throw cancel
                } catch (error: OutOfMemoryError) {
                    runCatching { conversation.cancelProcess() }
                    closeEngine()
                    throw ModelRequestException(AgentFailure.OUT_OF_MEMORY, error)
                } catch (error: Exception) {
                    runCatching { conversation.cancelProcess() }.exceptionOrNull()?.let(error::addSuppressed)
                    closeConversation()
                    if (engineOnGpu && canRetryOnCpu && !emitted) {
                        gpuFailure = error
                    } else {
                        throw ModelRequestException(AgentFailure.LOCAL_MODEL_ERROR, error)
                    }
                } finally {
                    activeConversation = null
                }
                if (gpuFailure == null) break
                Log.w(TAG, "GPU inference failed before first token, retrying on CPU", gpuFailure)
                markGpuFailed(file)
                closeEngine()
                canRetryOnCpu = false
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun acquireConversation(
        active: Engine,
        request: LocalInferenceRequest,
        thinkingConfig: ThinkingConfig,
    ): Conversation {
        val key = ConversationCacheKey(
            systemInstruction = request.systemInstruction,
            thinkingConfig = thinkingConfig,
            toolDescriptions = request.toolDescriptions,
        )
        val existing = cachedConversation
        if (existing != null && cachedKey == key && cachedHistory == request.history) {
            return existing
        }
        closeConversation()
        val created = createConversation(active, request, thinkingConfig)
        cachedConversation = created
        cachedKey = key
        cachedHistory = request.history
        return created
    }

    @OptIn(ExperimentalApi::class)
    private fun createConversation(
        active: Engine,
        request: LocalInferenceRequest,
        thinkingConfig: ThinkingConfig,
    ): Conversation {
        val toolProviders = request.toolDescriptions.map { json -> tool(JsonOpenApiTool(json)) }
        ExperimentalFlags.enableConversationConstrainedDecoding = toolProviders.isNotEmpty()
        return active.createConversation(
            ConversationConfig(
                systemInstruction = request.systemInstruction?.takeIf { it.isNotBlank() }?.let { Contents.of(it) },
                initialMessages = request.history.map { it.toNativeMessage() },
                tools = toolProviders,
                automaticToolCalling = false,
                maxOutputToken = MAX_OUTPUT_TOKENS,
                thinkingConfig = thinkingConfig,
            ),
        )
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
        val created = gpu ?: try {
            Engine(engineConfig(file, Backend.CPU())).also { it.initialize() }
        } catch (oom: OutOfMemoryError) {
            throw ModelRequestException(AgentFailure.OUT_OF_MEMORY, oom)
        } catch (error: Throwable) {
            throw ModelRequestException(AgentFailure.LOCAL_MODEL_ERROR, error)
        }
        engine = created
        engineFile = file
        engineOnGpu = gpu != null
        return created
    }

    private fun initializedEngine(file: File, backend: Backend): Engine? {
        val candidate = Engine(engineConfig(file, backend))
        return try {
            candidate.initialize()
            candidate
        } catch (error: Throwable) {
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

    private fun supportsThinkingFile(file: File): Boolean = thinkingSupport.getOrPut(file.absolutePath) {
        runCatching {
            ModelInfo.from(file.absolutePath).use { info -> (info as? ModelInfo.Llm)?.supportsThinking() ?: false }
        }.getOrDefault(false)
    }

    private fun thinkingConfig(installed: InstalledLocalModel, effort: ThinkingEffort): ThinkingConfig {
        if (!supportsThinking(installed)) return ThinkingConfig(enableThinking = false)
        return when (effort) {
            ThinkingEffort.OFF -> ThinkingConfig(enableThinking = false)
            ThinkingEffort.LOW -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 512)
            ThinkingEffort.MEDIUM -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 1024)
            ThinkingEffort.HIGH -> ThinkingConfig(enableThinking = true, thinkingTokenBudget = 2048)
        }
    }

    private fun gpuKey(file: File) = "$KEY_GPU_FAILED${file.name}:${file.length()}:${file.lastModified()}"

    private fun markGpuFailed(file: File) {
        preferences.edit { putBoolean(gpuKey(file), true) }
    }

    private fun closeConversation() {
        val current = cachedConversation
        cachedConversation = null
        cachedKey = null
        cachedHistory = emptyList()
        runCatching { current?.close() }
    }

    private fun closeEngine() {
        closeConversation()
        val current = engine
        engine = null
        engineFile = null
        engineOnGpu = false
        runCatching { current?.close() }
    }

    private fun extractTextContent(message: Message): String =
        message.contents.contents
            .filterIsInstance<Content.Text>()
            .joinToString("") { it.text }

    private fun LocalInferenceMessage.toNativeMessage(): Message = when (role) {
        Role.TOOL -> {
            val parts = toolResponses.map { (name, payload) -> Content.ToolResponse(name, payload) }
            Message.tool(Contents.of(parts))
        }
        Role.MODEL -> {
            val contents = if (text.isNotEmpty()) Contents.of(Content.Text(text)) else Contents.of(emptyList())
            val calls = toolCalls.map { call ->
                @Suppress("UNCHECKED_CAST")
                val nonNullArgs = call.arguments.filterValues { it != null } as Map<String, Any>
                ToolCall(call.name, nonNullArgs)
            }
            Message.model(contents = contents, toolCalls = calls)
        }
        Role.SYSTEM -> Message.system(text)
        Role.USER -> Message.user(text)
    }

    private data class ConversationCacheKey(
        val systemInstruction: String?,
        val thinkingConfig: ThinkingConfig,
        val toolDescriptions: List<String>,
    )

    private class JsonOpenApiTool(private val descriptionJson: String) : OpenApiTool {
        override fun getToolDescriptionJsonString(): String = descriptionJson

        override fun execute(paramsJsonString: String): String = "{}"
    }

    private companion object {
        const val TAG = "LocalModelEngine"
        const val PREFERENCES = "local_generation"
        const val KEY_GPU_FAILED = "gpu_failed:"
        const val MAX_CONTEXT_TOKENS = 4096
        const val MAX_OUTPUT_TOKENS = 1024
        const val IDLE_TIMEOUT_MS = 30_000L
    }
}

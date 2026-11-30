package com.example.looma.data.assistant.runtime

import com.example.looma.data.assistant.sessions.CompactionResult
import com.example.looma.data.assistant.sessions.ContextCompactor
import com.example.looma.data.assistant.sessions.DefaultLlmSessionManager
import com.example.looma.data.assistant.sessions.LlmSessionManager
import com.example.looma.data.assistant.sessions.SummarizationContextCompactor
import com.example.looma.data.assistant.tools.ParsedToolCall
import com.example.looma.data.assistant.tools.ToolDispatcher
import com.example.looma.data.assistant.tools.ToolSpec
import com.example.looma.data.assistant.tools.ToolsProvider
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class DefaultAgentRuntimeExecutor(
    override val sessionManager: LlmSessionManager = DefaultLlmSessionManager(),
    private val toolDispatcher: ToolDispatcher = ToolDispatcher(),
    private val contextCompactor: ContextCompactor? = SummarizationContextCompactor(),
) : AgentRuntimeExecutor {
    private val activeJob = AtomicReference<Job?>(null)
    private val activeBackend = AtomicReference<LlmRuntimeBackend?>(null)

    override suspend fun execute(
        backend: LlmRuntimeBackend,
        request: AgentRequest,
        tools: ToolsProvider?,
        onStep: (AgentStep) -> Unit,
    ): LlmResult<AgentResponse> = coroutineScope {
        val job = currentCoroutineContext()[Job]
        activeJob.getAndSet(job)?.cancel()
        activeBackend.set(backend)
        try {
            val useNativeTools = backend.supportsNativeToolCalling && tools != null
            val toolSpecs = tools?.specs().orEmpty()
            val systemInstruction = buildSystemInstruction(request.systemInstruction, tools, useNativeTools)
            sessionManager.ensureSession(backend, systemInstruction)

            val steps = mutableListOf<AgentStep>()
            val thinkingTotal = StringBuilder()
            val maxSteps = request.maxSteps.coerceAtLeast(1)
            var nextMessages = listOf(LlmMessage(LlmRole.User, request.question))

            for (stepIndex in 0 until maxSteps) {
                if (stepIndex == 0) {
                    contextCompactor?.compactIfNeeded(sessionManager, backend)
                }
                val stepLabel = if (stepIndex == 0) "generate" else steps.lastOrNull()?.label ?: "tool"
                if (stepIndex == 0) {
                    val initialStep = AgentStep(label = stepLabel)
                    steps.add(initialStep)
                    onStep(initialStep)
                }

                when (
                    val outcome = sessionManager.generateTurnResponse(
                        inputMessages = nextMessages,
                        tools = if (useNativeTools) toolSpecs else emptyList(),
                        responseMimeType = request.responseMimeType,
                        maxOutputTokens = request.maxOutputTokens,
                        thinkingEffort = request.thinkingEffort,
                    )
                ) {
                    is LlmResult.Failure -> return@coroutineScope outcome
                    is LlmResult.Success -> {
                        val response = outcome.value
                        if (response.thinking.isNotEmpty()) {
                            thinkingTotal.append(response.thinking)
                        }
                        val toolCalls = resolveToolCalls(tools, response.toolCalls, response.text)
                        if (toolCalls.isEmpty()) {
                            return@coroutineScope LlmResult.Success(
                                value = AgentResponse(
                                    text = response.text,
                                    thinking = thinkingTotal.toString(),
                                    steps = steps,
                                    metadata = outcome.metadata,
                                    finishReason = response.finishReason,
                                ),
                                metadata = outcome.metadata,
                            )
                        }
                        val toolMessages = executeToolCalls(
                            tools = tools!!,
                            toolCalls = toolCalls,
                            useNativeTools = useNativeTools,
                            metadata = outcome.metadata,
                            steps = steps,
                            onStep = onStep,
                            maxOutputChars = maxToolOutputChars(backend),
                        )
                        if (stepIndex == maxSteps - 1) {
                            val finalMessages = appendFinalAnswerPrompt(toolMessages, useNativeTools)
                            return@coroutineScope when (
                                val finalOutcome = sessionManager.generateTurnResponse(
                                    inputMessages = finalMessages,
                                    tools = emptyList(),
                                    responseMimeType = request.responseMimeType,
                                    maxOutputTokens = request.maxOutputTokens,
                                    thinkingEffort = request.thinkingEffort,
                                )
                            ) {
                                is LlmResult.Failure -> finalOutcome
                                is LlmResult.Success -> {
                                    val finalResponse = finalOutcome.value
                                    if (finalResponse.thinking.isNotEmpty()) {
                                        thinkingTotal.append(finalResponse.thinking)
                                    }
                                    val leakedCalls = resolveToolCalls(tools, finalResponse.toolCalls, finalResponse.text)
                                    if (leakedCalls.isNotEmpty()) {
                                        LlmResult.Failure(LlmError(LlmError.FAILED, "Max agent steps reached"))
                                    } else {
                                        LlmResult.Success(
                                            value = AgentResponse(
                                                text = finalResponse.text,
                                                thinking = thinkingTotal.toString(),
                                                steps = steps,
                                                metadata = finalOutcome.metadata,
                                                finishReason = finalResponse.finishReason,
                                            ),
                                            metadata = finalOutcome.metadata,
                                        )
                                    }
                                }
                            }
                        }
                        nextMessages = toolMessages
                    }
                }
            }
            LlmResult.Failure(LlmError(LlmError.FAILED, "Max agent steps reached"))
        } finally {
            activeJob.compareAndSet(job, null)
        }
    }

    override fun executeStream(
        backend: LlmRuntimeBackend,
        request: AgentRequest,
        tools: ToolsProvider?,
    ): Flow<AgentEvent> = channelFlow {
        activeJob.getAndSet(null)?.cancel()
        send(AgentEvent.LoopInitiated)
        val runJob = launch(start = CoroutineStart.LAZY) {
            activeBackend.set(backend)
            val useNativeTools = backend.supportsNativeToolCalling && tools != null
            val toolSpecs = tools?.specs().orEmpty()
            val systemInstruction = buildSystemInstruction(request.systemInstruction, tools, useNativeTools)
            sessionManager.ensureSession(backend, systemInstruction)

            val steps = mutableListOf<AgentStep>()
            val thinkingTotal = StringBuilder()
            val maxSteps = request.maxSteps.coerceAtLeast(1)
            var nextMessages = listOf(LlmMessage(LlmRole.User, request.question))

            for (stepIndex in 0 until maxSteps) {
                val compaction = if (stepIndex == 0) {
                    contextCompactor?.compactIfNeeded(sessionManager, backend)
                } else {
                    null
                }
                if (compaction != null && compaction.compacted) {
                    send(AgentEvent.ContextCompacted(compaction))
                }
                val stepLabel = if (stepIndex == 0) "generate" else steps.lastOrNull()?.label ?: "tool"
                if (stepIndex == 0) {
                    steps.add(AgentStep(label = stepLabel))
                }
                send(AgentEvent.StepStarted(label = stepLabel))

                val textBuilder = StringBuilder()
                val pendingBuffer = StringBuilder()
                val nativeToolCalls = mutableListOf<LlmToolCall>()
                var bufferMode = if (tools != null && !useNativeTools) {
                    StreamBufferMode.UNDECIDED
                } else {
                    StreamBufferMode.PASSTHROUGH
                }
                var lastMetadata = LlmMetadata()
                var lastFinishReason: LlmFinishReason? = null
                var failed = false

                sessionManager.generateTurnStream(
                    inputMessages = nextMessages,
                    tools = if (useNativeTools) toolSpecs else emptyList(),
                    responseMimeType = request.responseMimeType,
                    maxOutputTokens = request.maxOutputTokens,
                    thinkingEffort = request.thinkingEffort,
                ).collect { outcome ->
                    when (outcome) {
                        is LlmResult.Failure -> {
                            failed = true
                            send(AgentEvent.Error(outcome.error))
                        }
                        is LlmResult.Success -> {
                            lastMetadata = outcome.metadata
                            val chunk = outcome.value
                            val token = chunk.text
                            val thinking = chunk.thinking
                            if (chunk.toolCalls.isNotEmpty()) {
                                nativeToolCalls.addAll(chunk.toolCalls)
                            }
                            if (chunk.finishReason != null) {
                                lastFinishReason = chunk.finishReason
                            }
                            textBuilder.append(token)
                            if (thinking.isNotEmpty()) {
                                thinkingTotal.append(thinking)
                            }
                            when (bufferMode) {
                                StreamBufferMode.PASSTHROUGH -> {
                                    if (token.isNotEmpty() || thinking.isNotEmpty()) {
                                        send(AgentEvent.StreamToken(token = token, thinking = thinking))
                                    }
                                }
                                StreamBufferMode.BUFFERING -> {
                                    pendingBuffer.append(token)
                                    if (thinking.isNotEmpty()) {
                                        send(AgentEvent.StreamToken(token = "", thinking = thinking))
                                    }
                                }
                                StreamBufferMode.UNDECIDED -> {
                                    pendingBuffer.append(token)
                                    val firstNonWs = pendingBuffer.firstOrNull { !it.isWhitespace() }
                                    when {
                                        firstNonWs == null -> {
                                            if (thinking.isNotEmpty()) {
                                                send(AgentEvent.StreamToken(token = "", thinking = thinking))
                                            }
                                        }
                                        firstNonWs == '{' -> {
                                            bufferMode = StreamBufferMode.BUFFERING
                                            if (thinking.isNotEmpty()) {
                                                send(AgentEvent.StreamToken(token = "", thinking = thinking))
                                            }
                                        }
                                        else -> {
                                            bufferMode = StreamBufferMode.PASSTHROUGH
                                            val flushed = pendingBuffer.toString()
                                            pendingBuffer.clear()
                                            if (flushed.isNotEmpty() || thinking.isNotEmpty()) {
                                                send(AgentEvent.StreamToken(token = flushed, thinking = thinking))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (failed) return@launch

                val cleaned = textBuilder.toString()
                val toolCalls = resolveToolCalls(tools, nativeToolCalls, cleaned)
                if (toolCalls.isEmpty()) {
                    if (pendingBuffer.isNotEmpty()) {
                        send(AgentEvent.StreamToken(token = pendingBuffer.toString()))
                    }
                    send(
                        AgentEvent.LoopTerminated(
                            AgentResponse(
                                text = cleaned,
                                thinking = thinkingTotal.toString(),
                                steps = steps,
                                metadata = lastMetadata,
                                finishReason = lastFinishReason,
                            ),
                        ),
                    )
                    return@launch
                }
                val toolMessages = executeToolCallsStream(
                    tools = tools!!,
                    toolCalls = toolCalls,
                    useNativeTools = useNativeTools,
                    metadata = lastMetadata,
                    steps = steps,
                    emitEvent = { send(it) },
                    maxOutputChars = maxToolOutputChars(backend),
                )
                if (stepIndex == maxSteps - 1) {
                    send(AgentEvent.StepStarted(label = "generate"))
                    val finalTextBuilder = StringBuilder()
                    val finalNativeToolCalls = mutableListOf<LlmToolCall>()
                    var finalFailed = false
                    var finalMetadata = lastMetadata
                    var finalFinishReason: LlmFinishReason? = null
                    val finalMessages = appendFinalAnswerPrompt(toolMessages, useNativeTools)
                    sessionManager.generateTurnStream(
                        inputMessages = finalMessages,
                        tools = emptyList(),
                        responseMimeType = request.responseMimeType,
                        maxOutputTokens = request.maxOutputTokens,
                        thinkingEffort = request.thinkingEffort,
                    ).collect { outcome ->
                        when (outcome) {
                            is LlmResult.Failure -> {
                                finalFailed = true
                                send(AgentEvent.Error(outcome.error))
                            }
                            is LlmResult.Success -> {
                                finalMetadata = outcome.metadata
                                val chunk = outcome.value
                                val token = chunk.text
                                val thinking = chunk.thinking
                                if (chunk.toolCalls.isNotEmpty()) {
                                    finalNativeToolCalls.addAll(chunk.toolCalls)
                                }
                                if (chunk.finishReason != null) {
                                    finalFinishReason = chunk.finishReason
                                }
                                finalTextBuilder.append(token)
                                if (thinking.isNotEmpty()) {
                                    thinkingTotal.append(thinking)
                                    send(AgentEvent.StreamToken(token = "", thinking = thinking))
                                }
                            }
                        }
                    }
                    if (!finalFailed) {
                        val finalText = finalTextBuilder.toString()
                        if (resolveToolCalls(tools, finalNativeToolCalls, finalText).isNotEmpty()) {
                            send(AgentEvent.Error(LlmError(LlmError.FAILED, "Max agent steps reached")))
                        } else {
                            if (finalText.isNotEmpty()) {
                                send(AgentEvent.StreamToken(token = finalText))
                            }
                            send(
                                AgentEvent.LoopTerminated(
                                    AgentResponse(
                                        text = finalText,
                                        thinking = thinkingTotal.toString(),
                                        steps = steps,
                                        metadata = finalMetadata,
                                        finishReason = finalFinishReason,
                                    ),
                                ),
                            )
                        }
                    }
                    return@launch
                }
                nextMessages = toolMessages
            }
            send(AgentEvent.Error(LlmError(LlmError.FAILED, "Max agent steps reached")))
        }
        activeJob.getAndSet(runJob)?.cancel()
        runJob.start()
        try {
            runJob.join()
            if (runJob.isCancelled && isActive) {
                send(AgentEvent.LoopCancelled)
            }
        } catch (e: CancellationException) {
            runJob.cancel(e)
            throw e
        } finally {
            activeJob.compareAndSet(runJob, null)
        }
    }

    override suspend fun compactContext(): CompactionResult {
        val compactor = contextCompactor ?: return CompactionResult(compacted = false)
        return sessionManager.compactIfNeeded(compactor)
    }

    override suspend fun interrupt() {
        activeJob.getAndSet(null)?.cancel()
        activeBackend.get()?.stop()
        sessionManager.stopResponse()
    }

    override suspend fun resetSession() {
        interrupt()
        sessionManager.resetSession()
    }

    override suspend fun cleanUp() {
        resetSession()
        activeBackend.set(null)
    }

    private fun resolveToolCalls(
        tools: ToolsProvider?,
        nativeToolCalls: List<LlmToolCall>,
        text: String,
    ): List<ParsedToolCall> {
        if (tools == null) return emptyList()
        if (nativeToolCalls.isNotEmpty()) {
            return toolDispatcher.fromNativeToolCalls(nativeToolCalls)
        }
        return toolDispatcher.extractToolCalls(text, tools)
    }

    private suspend fun executeToolCalls(
        tools: ToolsProvider,
        toolCalls: List<ParsedToolCall>,
        useNativeTools: Boolean,
        metadata: LlmMetadata,
        steps: MutableList<AgentStep>,
        onStep: (AgentStep) -> Unit,
        maxOutputChars: Int,
    ): List<LlmMessage> = executeToolCallsInternal(
        tools = tools,
        toolCalls = toolCalls,
        useNativeTools = useNativeTools,
        metadata = metadata,
        steps = steps,
        onStep = onStep,
        emitEvent = null,
        maxOutputChars = maxOutputChars,
    )

    private suspend fun executeToolCallsStream(
        tools: ToolsProvider,
        toolCalls: List<ParsedToolCall>,
        useNativeTools: Boolean,
        metadata: LlmMetadata,
        steps: MutableList<AgentStep>,
        emitEvent: suspend (AgentEvent) -> Unit,
        maxOutputChars: Int,
    ): List<LlmMessage> = executeToolCallsInternal(
        tools = tools,
        toolCalls = toolCalls,
        useNativeTools = useNativeTools,
        metadata = metadata,
        steps = steps,
        onStep = null,
        emitEvent = emitEvent,
        maxOutputChars = maxOutputChars,
    )

    private suspend fun executeToolCallsInternal(
        tools: ToolsProvider,
        toolCalls: List<ParsedToolCall>,
        useNativeTools: Boolean,
        metadata: LlmMetadata,
        steps: MutableList<AgentStep>,
        onStep: ((AgentStep) -> Unit)?,
        emitEvent: (suspend (AgentEvent) -> Unit)?,
        maxOutputChars: Int,
    ): List<LlmMessage> {
        val toolMessages = mutableListOf<LlmMessage>()
        val textParts = mutableListOf<String>()
        for (toolCall in toolCalls) {
            val toolStep = AgentStep(label = toolCall.name, metadata = metadata)
            steps.add(toolStep)
            onStep?.invoke(toolStep)
            emitEvent?.invoke(AgentEvent.ToolCallStarted(toolCall.name, toolCall.argumentsJson, toolCall.id))
            val dispatched = toolDispatcher.dispatch(tools, toolCall)
            val result = if (dispatched.output.length > maxOutputChars) {
                dispatched.copy(output = dispatched.output.take(maxOutputChars) + TRUNCATED_OUTPUT_SUFFIX)
            } else {
                dispatched
            }
            emitEvent?.invoke(AgentEvent.ToolCallFinished(toolCall.name, result.output, result.isError, toolCall.id))
            if (useNativeTools) {
                toolMessages.add(
                    LlmMessage(
                        role = LlmRole.Tool,
                        content = result.output,
                        toolCallId = toolCall.id.ifBlank { null },
                        toolName = toolCall.name,
                        isToolError = result.isError,
                    ),
                )
            } else {
                textParts.add(formatToolResult(toolCall.name, result.output, result.isError))
            }
        }
        if (!useNativeTools) {
            toolMessages.add(LlmMessage(role = LlmRole.User, content = textParts.joinToString("\n\n")))
        }
        return toolMessages
    }

    private fun appendFinalAnswerPrompt(
        toolMessages: List<LlmMessage>,
        useNativeTools: Boolean,
    ): List<LlmMessage> {
        if (useNativeTools) {
            return toolMessages + LlmMessage(role = LlmRole.User, content = FINAL_ANSWER_SUFFIX)
        }
        val combined = toolMessages.joinToString("\n\n") { it.content }
        return listOf(LlmMessage(role = LlmRole.User, content = "$combined\n\n$FINAL_ANSWER_SUFFIX"))
    }

    private fun buildSystemInstruction(
        base: String?,
        tools: ToolsProvider?,
        useNativeTools: Boolean,
    ): String? {
        if (useNativeTools) return base
        val specs = tools?.specs().orEmpty()
        if (specs.isEmpty()) return base
        val toolsBlock = buildString {
            appendLine("Available tools (when you need a tool, respond ONLY with JSON {\"tool\":\"<name>\",\"arguments\":{...}}):")
            specs.forEach { spec ->
                append("- ").append(spec.name).append(": ").append(spec.description)
                if (
                    spec.parametersSchemaJson.isNotBlank() &&
                    spec.parametersSchemaJson != "{}" &&
                    spec.parametersSchemaJson != ToolSpec.DEFAULT_PARAMETERS_SCHEMA_JSON
                ) {
                    append(" | schema: ").append(spec.parametersSchemaJson)
                }
                appendLine()
            }
        }.trim()
        return if (base.isNullOrBlank()) toolsBlock else "$base\n\n$toolsBlock"
    }

    private fun formatToolResult(name: String, output: String, isError: Boolean): String =
        if (isError) "Tool '$name' error:\n$output" else "Tool '$name' result:\n$output"

    private fun maxToolOutputChars(backend: LlmRuntimeBackend): Int =
        (DefaultLlmSessionManager.effectiveMaxTokens(backend) / TOOL_OUTPUT_CONTEXT_DIVISOR)
            .coerceAtLeast(MIN_TOOL_OUTPUT_CHARS)

    private enum class StreamBufferMode {
        UNDECIDED,
        BUFFERING,
        PASSTHROUGH,
    }

    private companion object {
        const val TOOL_OUTPUT_CONTEXT_DIVISOR = 4
        const val MIN_TOOL_OUTPUT_CHARS = 512
        const val TRUNCATED_OUTPUT_SUFFIX = "\n…[truncated]"
        const val FINAL_ANSWER_SUFFIX =
            "You have reached the tool call limit. Provide your final answer now based on the information already gathered, without calling any more tools."
    }
}

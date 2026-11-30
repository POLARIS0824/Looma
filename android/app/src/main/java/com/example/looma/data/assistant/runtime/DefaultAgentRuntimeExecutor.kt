package com.example.looma.data.assistant.runtime

import com.example.looma.data.assistant.sessions.ContextCompactor
import com.example.looma.data.assistant.sessions.DefaultLlmSessionManager
import com.example.looma.data.assistant.sessions.LlmSessionManager
import com.example.looma.data.assistant.sessions.SummarizationContextCompactor
import com.example.looma.data.assistant.tools.ParsedToolCall
import com.example.looma.data.assistant.tools.ToolDispatcher
import com.example.looma.data.assistant.tools.ToolResult
import com.example.looma.data.assistant.tools.ToolSpec
import com.example.looma.data.assistant.tools.ToolsProvider
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

    override fun executeStream(
        backend: LlmRuntimeBackend,
        request: AgentRequest,
        tools: ToolsProvider?,
    ): Flow<AgentEvent> = channelFlow {
        activeJob.getAndSet(null)?.cancel()
        send(AgentEvent.LoopInitiated)
        val runJob = launch(start = CoroutineStart.LAZY) {
            backend.withTurn { runLoop(backend, request, tools) { send(it) } }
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

    override suspend fun interrupt() {
        activeJob.getAndSet(null)?.cancel()
        activeBackend.get()?.stop()
        sessionManager.stopResponse()
    }

    override suspend fun resetSession() {
        interrupt()
        sessionManager.resetSession()
    }

    private suspend fun runLoop(
        backend: LlmRuntimeBackend,
        request: AgentRequest,
        tools: ToolsProvider?,
        emit: suspend (AgentEvent) -> Unit,
    ) {
        activeBackend.set(backend)
        val useNativeTools = backend.supportsNativeToolCalling && tools != null
        val toolSpecs = tools?.specs().orEmpty()
        sessionManager.ensureSession(backend, buildSystemInstruction(request.systemInstruction, toolSpecs, useNativeTools))
        contextCompactor?.compactIfNeeded(sessionManager, backend)
            ?.takeIf { it.compacted }
            ?.let { emit(AgentEvent.ContextCompacted(it)) }

        val thinkingTotal = StringBuilder()
        val maxSteps = request.maxSteps.coerceAtLeast(1)
        var nextMessages = listOf(LlmMessage(LlmRole.User, request.question))

        for (step in 0..maxSteps) {
            val finalTurn = step == maxSteps
            emit(AgentEvent.StepStarted(if (step == 0 || finalTurn) "generate" else "tool"))
            val turn = streamTurn(
                messages = nextMessages,
                tools = if (useNativeTools && !finalTurn) toolSpecs else emptyList(),
                bufferToolJson = tools != null && !useNativeTools && !finalTurn,
                request = request,
                thinkingTotal = thinkingTotal,
                emit = emit,
            ) ?: return
            val toolCalls = if (finalTurn) emptyList() else resolveToolCalls(tools, turn.toolCalls, turn.text)
            if (toolCalls.isEmpty()) {
                if (turn.pending.isNotEmpty()) emit(AgentEvent.StreamToken(token = turn.pending))
                emit(
                    AgentEvent.LoopTerminated(
                        AgentResponse(
                            text = turn.text,
                            thinking = thinkingTotal.toString(),
                            trace = turn.trace,
                            finishReason = turn.finishReason,
                        ),
                    ),
                )
                return
            }
            val toolMessages = executeTools(tools!!, toolCalls, useNativeTools, maxToolOutputTokens(backend), emit)
            nextMessages = if (step == maxSteps - 1) {
                appendFinalAnswerPrompt(toolMessages, useNativeTools)
            } else {
                toolMessages
            }
        }
    }

    private suspend fun streamTurn(
        messages: List<LlmMessage>,
        tools: List<ToolSpec>,
        bufferToolJson: Boolean,
        request: AgentRequest,
        thinkingTotal: StringBuilder,
        emit: suspend (AgentEvent) -> Unit,
    ): TurnOutput? {
        val text = StringBuilder()
        val pending = StringBuilder()
        val toolCalls = mutableListOf<LlmToolCall>()
        var mode = if (bufferToolJson) BufferMode.Undecided else BufferMode.Passthrough
        var trace: InferenceTrace? = null
        var finishReason: LlmFinishReason? = null
        var failed = false
        sessionManager.streamTurn(
            inputMessages = messages,
            tools = tools,
            responseMimeType = request.responseMimeType,
            maxOutputTokens = request.maxOutputTokens,
            thinkingEffort = request.thinkingEffort,
        ).collect { event ->
            when (event) {
                is LlmEvent.Failed -> {
                    failed = true
                    emit(AgentEvent.Error(event.error))
                }
                is LlmEvent.Trace -> trace = event.trace
                is LlmEvent.ToolCall -> toolCalls.add(event.call)
                is LlmEvent.Finished -> finishReason = event.reason
                is LlmEvent.ThinkingDelta -> if (event.text.isNotEmpty()) {
                    thinkingTotal.append(event.text)
                    emit(AgentEvent.StreamToken(token = "", thinking = event.text))
                }
                is LlmEvent.TextDelta -> {
                    text.append(event.text)
                    when (mode) {
                        BufferMode.Passthrough -> if (event.text.isNotEmpty()) {
                            emit(AgentEvent.StreamToken(token = event.text))
                        }
                        BufferMode.Buffering -> pending.append(event.text)
                        BufferMode.Undecided -> {
                            pending.append(event.text)
                            when (pending.firstOrNull { !it.isWhitespace() }) {
                                null -> Unit
                                '{' -> mode = BufferMode.Buffering
                                else -> {
                                    mode = BufferMode.Passthrough
                                    emit(AgentEvent.StreamToken(token = pending.toString()))
                                    pending.clear()
                                }
                            }
                        }
                    }
                }
            }
        }
        if (failed) return null
        return TurnOutput(text.toString(), pending.toString(), toolCalls, trace, finishReason)
    }

    private fun resolveToolCalls(
        tools: ToolsProvider?,
        nativeToolCalls: List<LlmToolCall>,
        text: String,
    ): List<ParsedToolCall> {
        if (tools == null) return emptyList()
        if (nativeToolCalls.isNotEmpty()) return toolDispatcher.fromNativeToolCalls(nativeToolCalls)
        return toolDispatcher.extractToolCalls(text, tools)
    }

    private suspend fun executeTools(
        tools: ToolsProvider,
        toolCalls: List<ParsedToolCall>,
        useNativeTools: Boolean,
        maxOutputTokens: Int,
        emit: suspend (AgentEvent) -> Unit,
    ): List<LlmMessage> {
        val results = arrayOfNulls<ToolResult>(toolCalls.size)
        var index = 0
        while (index < toolCalls.size) {
            val readOnly = toolDispatcher.isReadOnly(tools, toolCalls[index].name)
            var end = index + 1
            if (readOnly) {
                while (end < toolCalls.size && toolDispatcher.isReadOnly(tools, toolCalls[end].name)) end++
            }
            val group = index until end
            group.forEach { i ->
                val call = toolCalls[i]
                emit(AgentEvent.ToolCallStarted(call.name, call.argumentsJson, call.id))
            }
            coroutineScope {
                group.map { i ->
                    async {
                        val call = toolCalls[i]
                        val result = toolDispatcher.dispatch(tools, call).truncated(maxOutputTokens)
                        results[i] = result
                        emit(AgentEvent.ToolCallFinished(call.name, result.output, result.isError, call.id))
                    }
                }.awaitAll()
            }
            index = end
        }
        if (!useNativeTools) {
            val combined = toolCalls.indices.joinToString("\n\n") { i ->
                val result = results[i]!!
                val name = toolCalls[i].name
                if (result.isError) "Tool '$name' error:\n${result.output}" else "Tool '$name' result:\n${result.output}"
            }
            return listOf(LlmMessage(role = LlmRole.User, content = combined))
        }
        return toolCalls.indices.map { i ->
            val result = results[i]!!
            LlmMessage(
                role = LlmRole.Tool,
                content = result.output,
                toolCallId = toolCalls[i].id.ifBlank { null },
                toolName = toolCalls[i].name,
                isToolError = result.isError,
            )
        }
    }

    private fun ToolResult.truncated(maxTokens: Int): ToolResult {
        if (TokenEstimator.text(output) <= maxTokens) return this
        var tokens = 0
        var end = 0
        while (end < output.length) {
            tokens += if (output[end].code < 128) 1 else 4
            if (tokens > maxTokens * 4) break
            end++
        }
        val kept = output.take(end)
        return copy(output = kept + truncatedSuffix(kept.length, output.length))
    }

    private fun truncatedSuffix(shown: Int, total: Int): String =
        "\n…[truncated: showing $shown of $total characters. Request a smaller range or a narrower query for the rest.]"

    private fun appendFinalAnswerPrompt(toolMessages: List<LlmMessage>, useNativeTools: Boolean): List<LlmMessage> {
        if (useNativeTools) return toolMessages + LlmMessage(role = LlmRole.User, content = FINAL_ANSWER_SUFFIX)
        val combined = toolMessages.joinToString("\n\n") { it.content }
        return listOf(LlmMessage(role = LlmRole.User, content = "$combined\n\n$FINAL_ANSWER_SUFFIX"))
    }

    private fun buildSystemInstruction(base: String?, specs: List<ToolSpec>, useNativeTools: Boolean): String? {
        if (useNativeTools || specs.isEmpty()) return base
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

    private fun maxToolOutputTokens(backend: LlmRuntimeBackend): Int =
        (backend.limits.maxInputTokens / TOOL_OUTPUT_CONTEXT_DIVISOR).coerceAtLeast(MIN_TOOL_OUTPUT_TOKENS)

    private class TurnOutput(
        val text: String,
        val pending: String,
        val toolCalls: List<LlmToolCall>,
        val trace: InferenceTrace?,
        val finishReason: LlmFinishReason?,
    )

    private enum class BufferMode { Undecided, Buffering, Passthrough }

    private companion object {
        const val TOOL_OUTPUT_CONTEXT_DIVISOR = 4
        const val MIN_TOOL_OUTPUT_TOKENS = 512
        const val FINAL_ANSWER_SUFFIX =
            "Answer the user now using the information gathered so far. Do not call any more tools."
    }
}

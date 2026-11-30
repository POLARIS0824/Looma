package com.example.looma.data.assistant.sessions

import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.LlmGenerateRequest
import com.example.looma.data.assistant.runtime.LlmGenerateResponse
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmReasoningBlock
import com.example.looma.data.assistant.runtime.LlmResult
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import com.example.looma.data.assistant.runtime.LlmStreamChunk
import com.example.looma.data.assistant.runtime.LlmToolCall
import com.example.looma.data.assistant.tools.ToolSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class DefaultLlmSessionManager : LlmSessionManager {
    private val sessionMutex = Mutex()
    private val historyLock = Any()
    private val history = mutableListOf<LlmMessage>()

    @Volatile
    private var currentBackend: LlmRuntimeBackend? = null

    @Volatile
    private var currentSystemInstruction: String? = null

    override val backend: LlmRuntimeBackend?
        get() = currentBackend

    override val systemInstruction: String?
        get() = currentSystemInstruction

    override val messages: List<LlmMessage>
        get() = synchronized(historyLock) { history.toList() }

    override val supportsNativeToolCalling: Boolean
        get() = currentBackend?.supportsNativeToolCalling ?: false

    override suspend fun createSession(backend: LlmRuntimeBackend, systemInstruction: String?) {
        sessionMutex.withLock {
            val previous = currentBackend
            currentBackend = backend
            currentSystemInstruction = systemInstruction
            synchronized(historyLock) {
                history.clear()
            }
            if (previous != null && previous !== backend) {
                previous.resetSession()
            }
            backend.resetSession()
        }
    }

    override suspend fun ensureSession(backend: LlmRuntimeBackend, systemInstruction: String?) {
        sessionMutex.withLock {
            val previous = currentBackend
            val sameBackend = previous != null && previous.sessionKey == backend.sessionKey
            val sameInstruction = currentSystemInstruction == systemInstruction
            if (sameBackend && sameInstruction) {
                currentBackend = backend
                return@withLock
            }
            currentBackend = backend
            currentSystemInstruction = systemInstruction
            if (previous != null && previous !== backend) {
                previous.resetSession()
            }
            backend.resetSession()
        }
    }

    override suspend fun resetSession() {
        sessionMutex.withLock {
            synchronized(historyLock) {
                history.clear()
            }
            currentBackend?.resetSession()
        }
    }

    override suspend fun replaceHistory(messages: List<LlmMessage>) {
        sessionMutex.withLock {
            synchronized(historyLock) {
                history.clear()
                history.addAll(messages)
            }
            currentBackend?.resetSession()
        }
    }

    override fun estimateTokens(): Int =
        estimateTokenCount(currentSystemInstruction, messages)

    override fun contextUsage(): ContextUsage? {
        val active = currentBackend ?: return null
        val maxTokens = effectiveMaxTokens(active)
        if (maxTokens <= 0) return null
        val estimated = estimateTokens()
        return ContextUsage(
            estimatedTokens = estimated,
            maxTokens = maxTokens,
            ratio = (estimated.toFloat() / maxTokens.toFloat()).coerceAtLeast(0f),
        )
    }

    override suspend fun compactIfNeeded(compactor: ContextCompactor): CompactionResult {
        val active = currentBackend ?: return CompactionResult(compacted = false)
        return compactor.compactIfNeeded(this, active)
    }

    override suspend fun generateResponse(
        prompt: String,
        ephemeral: Boolean,
        responseMimeType: String?,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): LlmResult<String> = when (
        val outcome = generateTurnResponse(
            inputMessages = listOf(LlmMessage(LlmRole.User, prompt)),
            tools = emptyList(),
            ephemeral = ephemeral,
            responseMimeType = responseMimeType,
            maxOutputTokens = maxOutputTokens,
            thinkingEffort = thinkingEffort,
        )
    ) {
        is LlmResult.Success -> LlmResult.Success(outcome.value.text, outcome.metadata)
        is LlmResult.Failure -> outcome
    }

    override fun generateStream(
        prompt: String,
        ephemeral: Boolean,
        responseMimeType: String?,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): Flow<LlmResult<LlmStreamChunk>> = generateTurnStream(
        inputMessages = listOf(LlmMessage(LlmRole.User, prompt)),
        tools = emptyList(),
        ephemeral = ephemeral,
        responseMimeType = responseMimeType,
        maxOutputTokens = maxOutputTokens,
        thinkingEffort = thinkingEffort,
    )

    override suspend fun generateTurnResponse(
        inputMessages: List<LlmMessage>,
        tools: List<ToolSpec>,
        ephemeral: Boolean,
        responseMimeType: String?,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): LlmResult<LlmGenerateResponse> = sessionMutex.withLock {
        val activeBackend = currentBackend
            ?: return@withLock LlmResult.Failure(LlmError(LlmError.FAILED, "No active LLM session"))
        val requestMessages = if (ephemeral) {
            inputMessages
        } else {
            synchronized(historyLock) { history + inputMessages }
        }
        val request = LlmGenerateRequest(
            modelId = activeBackend.modelId,
            messages = requestMessages,
            systemInstruction = currentSystemInstruction,
            tools = tools,
            maxOutputTokens = maxOutputTokens,
            responseMimeType = responseMimeType,
            thinkingEffort = thinkingEffort,
            ephemeral = ephemeral,
        )
        val outcome = activeBackend.generate(request)
        if (!ephemeral && outcome is LlmResult.Success) {
            synchronized(historyLock) {
                history.addAll(inputMessages)
                history.add(
                    LlmMessage(
                        role = LlmRole.Model,
                        content = outcome.value.text,
                        toolCalls = outcome.value.toolCalls,
                        reasoning = outcome.value.reasoning,
                    ),
                )
            }
        }
        outcome
    }

    override fun generateTurnStream(
        inputMessages: List<LlmMessage>,
        tools: List<ToolSpec>,
        ephemeral: Boolean,
        responseMimeType: String?,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): Flow<LlmResult<LlmStreamChunk>> = flow {
        sessionMutex.withLock {
            val activeBackend = currentBackend ?: run {
                emit(LlmResult.Failure(LlmError(LlmError.FAILED, "No active LLM session")))
                return@withLock
            }
            val requestMessages = if (ephemeral) {
                inputMessages
            } else {
                synchronized(historyLock) { history + inputMessages }
            }
            val request = LlmGenerateRequest(
                modelId = activeBackend.modelId,
                messages = requestMessages,
                systemInstruction = currentSystemInstruction,
                tools = tools,
                maxOutputTokens = maxOutputTokens,
                responseMimeType = responseMimeType,
                thinkingEffort = thinkingEffort,
                ephemeral = ephemeral,
            )
            val accumulatedText = StringBuilder()
            val accumulatedToolCalls = mutableListOf<LlmToolCall>()
            val accumulatedReasoning = mutableListOf<LlmReasoningBlock>()
            var failed = false
            try {
                activeBackend.generateStream(request).collect { outcome ->
                    when (outcome) {
                        is LlmResult.Success -> {
                            accumulatedText.append(outcome.value.text)
                            if (outcome.value.toolCalls.isNotEmpty()) {
                                accumulatedToolCalls.addAll(outcome.value.toolCalls)
                            }
                            accumulatedReasoning.addAll(outcome.value.reasoning)
                        }
                        is LlmResult.Failure -> failed = true
                    }
                    emit(outcome)
                }
            } catch (cancel: CancellationException) {
                if (!ephemeral && (accumulatedText.isNotEmpty() || accumulatedToolCalls.isNotEmpty())) {
                    synchronized(historyLock) {
                        history.addAll(inputMessages)
                        history.add(
                            LlmMessage(
                                role = LlmRole.Model,
                                content = accumulatedText.toString(),
                                toolCalls = accumulatedToolCalls.toList(),
                                reasoning = accumulatedReasoning.toList(),
                            ),
                        )
                    }
                }
                throw cancel
            }
            if (!ephemeral && !failed && (accumulatedText.isNotEmpty() || accumulatedToolCalls.isNotEmpty())) {
                synchronized(historyLock) {
                    history.addAll(inputMessages)
                    history.add(
                        LlmMessage(
                            role = LlmRole.Model,
                            content = accumulatedText.toString(),
                            toolCalls = accumulatedToolCalls.toList(),
                            reasoning = accumulatedReasoning.toList(),
                        ),
                    )
                }
            }
        }
    }

    override suspend fun stopResponse() {
        currentBackend?.stop()
    }

    internal companion object {
        const val CHARS_PER_TOKEN = 4

        fun effectiveMaxTokens(backend: LlmRuntimeBackend): Int =
            if (backend.maxContextTokens > 0) backend.maxContextTokens
            else backend.contextBudgetChars / CHARS_PER_TOKEN

        fun estimateTextTokens(text: String?): Int {
            if (text.isNullOrEmpty()) return 0
            var ascii = 0
            var nonAscii = 0
            for (ch in text) {
                if (ch.code < 128) ascii++ else nonAscii++
            }
            return (ascii / CHARS_PER_TOKEN) + nonAscii
        }

        fun estimateMessageTokens(message: LlmMessage): Int {
            var ascii = 16
            var nonAscii = 0
            fun countText(text: String) {
                for (ch in text) {
                    if (ch.code < 128) ascii++ else nonAscii++
                }
            }
            countText(message.content)
            message.toolName?.let(::countText)
            for (call in message.toolCalls) {
                countText(call.name)
                countText(call.argumentsJson)
                ascii += 8
            }
            return (ascii / CHARS_PER_TOKEN) + nonAscii
        }

        fun estimateTokenCount(systemInstruction: String?, messages: List<LlmMessage>): Int {
            var ascii = 0
            var nonAscii = 0
            fun countText(text: String) {
                for (ch in text) {
                    if (ch.code < 128) ascii++ else nonAscii++
                }
            }
            systemInstruction?.let(::countText)
            for (msg in messages) {
                countText(msg.content)
                msg.toolName?.let(::countText)
                for (call in msg.toolCalls) {
                    countText(call.name)
                    countText(call.argumentsJson)
                    ascii += 8
                }
                ascii += 16
            }
            return (ascii / CHARS_PER_TOKEN) + nonAscii
        }
    }
}

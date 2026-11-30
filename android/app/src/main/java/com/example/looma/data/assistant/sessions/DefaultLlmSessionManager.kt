package com.example.looma.data.assistant.sessions

import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.LlmEvent
import com.example.looma.data.assistant.runtime.LlmGenerateRequest
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmReasoningBlock
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import com.example.looma.data.assistant.runtime.LlmToolCall
import com.example.looma.data.assistant.tools.ToolSpec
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

    override suspend fun ensureSession(backend: LlmRuntimeBackend, systemInstruction: String?) {
        sessionMutex.withLock {
            val previous = currentBackend
            if (previous?.sessionKey == backend.sessionKey && currentSystemInstruction == systemInstruction) {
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
            synchronized(historyLock) { history.clear() }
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

    override fun streamTurn(
        inputMessages: List<LlmMessage>,
        tools: List<ToolSpec>,
        ephemeral: Boolean,
        responseMimeType: String?,
        maxOutputTokens: Int?,
        thinkingEffort: ThinkingEffort?,
    ): Flow<LlmEvent> = flow {
        sessionMutex.withLock {
            val activeBackend = currentBackend ?: run {
                emit(LlmEvent.Failed(LlmError.Failed("No active LLM session")))
                return@withLock
            }
            val request = LlmGenerateRequest(
                modelId = activeBackend.modelId,
                messages = if (ephemeral) inputMessages else synchronized(historyLock) { history + inputMessages },
                systemInstruction = currentSystemInstruction,
                tools = tools,
                maxOutputTokens = maxOutputTokens,
                responseMimeType = responseMimeType,
                thinkingEffort = thinkingEffort,
                ephemeral = ephemeral,
            )
            val text = StringBuilder()
            val toolCalls = mutableListOf<LlmToolCall>()
            val reasoning = mutableListOf<LlmReasoningBlock>()
            var failed = false
            try {
                activeBackend.stream(request).collect { event ->
                    when (event) {
                        is LlmEvent.TextDelta -> text.append(event.text)
                        is LlmEvent.ToolCall -> toolCalls.add(event.call)
                        is LlmEvent.Finished -> reasoning.addAll(event.reasoning)
                        is LlmEvent.Failed -> failed = true
                        else -> Unit
                    }
                    emit(event)
                }
            } finally {
                if (!ephemeral && !failed && (text.isNotEmpty() || toolCalls.isNotEmpty())) {
                    synchronized(historyLock) {
                        history.addAll(inputMessages)
                        history.add(
                            LlmMessage(
                                role = LlmRole.Model,
                                content = text.toString(),
                                toolCalls = toolCalls.toList(),
                                reasoning = reasoning.toList(),
                            ),
                        )
                    }
                }
            }
        }
    }

    override suspend fun stopResponse() {
        currentBackend?.stop()
    }
}

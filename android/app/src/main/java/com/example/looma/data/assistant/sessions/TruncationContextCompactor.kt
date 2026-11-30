package com.example.looma.data.assistant.sessions

import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend

internal class TruncationContextCompactor(
    private val thresholdRatio: Float = 0.90f,
    private val targetRatio: Float = 0.50f,
) : ContextCompactor {
    override suspend fun compactIfNeeded(
        sessionManager: LlmSessionManager,
        backend: LlmRuntimeBackend,
        force: Boolean,
    ): CompactionResult {
        val messages = sessionManager.messages
        if (messages.size <= 2) return CompactionResult(compacted = false)
        val maxTokens = DefaultLlmSessionManager.effectiveMaxTokens(backend)
        if (maxTokens <= 0) return CompactionResult(compacted = false)
        val estimatedTokens = DefaultLlmSessionManager.estimateTokenCount(sessionManager.systemInstruction, messages)
        if (!force && estimatedTokens < (maxTokens * thresholdRatio).toInt()) {
            return CompactionResult(compacted = false, tokensBefore = estimatedTokens, tokensAfter = estimatedTokens)
        }

        val systemTokens = DefaultLlmSessionManager.estimateTextTokens(sessionManager.systemInstruction)
        val budgetTokens = ((maxTokens * targetRatio).toInt() - systemTokens).coerceAtLeast(1)

        var usedTokens = 0
        var startIndex = messages.size
        for (i in messages.indices.reversed()) {
            val msgTokens = DefaultLlmSessionManager.estimateMessageTokens(messages[i])
            if (startIndex < messages.size && usedTokens + msgTokens > budgetTokens) break
            usedTokens += msgTokens
            startIndex = i
        }
        while (startIndex > 0 && isToolResultMessage(messages[startIndex])) {
            startIndex--
        }
        if (startIndex <= 0 || startIndex >= messages.size) {
            return CompactionResult(compacted = false, tokensBefore = estimatedTokens, tokensAfter = estimatedTokens)
        }

        val kept = if (messages[startIndex].role == LlmRole.User && !isToolResultMessage(messages[startIndex])) {
            messages.subList(startIndex, messages.size).toList()
        } else {
            val anchorIdx = (startIndex - 1 downTo 0).firstOrNull {
                messages[it].role == LlmRole.User && !isToolResultMessage(messages[it])
            }
            if (anchorIdx == null) {
                messages.subList(startIndex, messages.size).toList()
            } else if (startIndex <= anchorIdx + 1) {
                if (anchorIdx == 0) {
                    return CompactionResult(compacted = false, tokensBefore = estimatedTokens, tokensAfter = estimatedTokens)
                }
                messages.subList(anchorIdx, messages.size).toList()
            } else {
                listOf(messages[anchorIdx]) + messages.subList(startIndex, messages.size)
            }
        }
        sessionManager.replaceHistory(kept)
        val tokensAfter = DefaultLlmSessionManager.estimateTokenCount(sessionManager.systemInstruction, kept)
        return CompactionResult(
            compacted = true,
            strategy = CompactionStrategy.Truncation,
            tokensBefore = estimatedTokens,
            tokensAfter = tokensAfter,
        )
    }

    private fun isToolResultMessage(message: LlmMessage): Boolean =
        message.role == LlmRole.Tool ||
            (message.role == LlmRole.User && TOOL_RESULT_PREFIX.containsMatchIn(message.content))

    private companion object {
        val TOOL_RESULT_PREFIX = Regex("^Tool '[^']+' (?:result|error):\\n")
    }
}

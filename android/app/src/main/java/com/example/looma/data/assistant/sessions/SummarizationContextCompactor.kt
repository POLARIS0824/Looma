package com.example.looma.data.assistant.sessions

import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmResult
import com.example.looma.data.assistant.runtime.LlmRole
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import kotlin.math.min

internal class SummarizationContextCompactor(
    private val thresholdRatio: Float = 0.75f,
    private val fallback: ContextCompactor? = TruncationContextCompactor(),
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

        val tokensLeft = maxTokens - estimatedTokens
        if (tokensLeft < MIN_TOKENS_LEFT_FOR_SUMMARIZATION) {
            return fallbackCompaction(sessionManager, backend, estimatedTokens)
        }
        val availableSummaryTokens =
            (tokensLeft - SUMMARY_PROMPT_OVERHEAD_TOKENS).coerceAtMost(MAX_SUMMARY_OUTPUT_TOKENS)
        val wordLimit = min(
            (availableSummaryTokens * WORD_TO_TOKEN_RATIO).toInt().coerceAtLeast(MIN_SUMMARY_WORD_LIMIT),
            MAX_SUMMARY_WORD_LIMIT,
        )

        val transcript = buildString {
            messages.forEach { msg ->
                when (msg.role) {
                    LlmRole.Tool -> {
                        append("Tool(").append(msg.toolName ?: "unknown").append("): ").appendLine(msg.content)
                    }
                    LlmRole.Model -> {
                        if (msg.content.isNotBlank()) {
                            append("Model: ").appendLine(msg.content)
                        }
                        if (msg.toolCalls.isNotEmpty()) {
                            append("Model toolCalls: ")
                            appendLine(msg.toolCalls.joinToString { "${it.name}(${it.argumentsJson})" })
                        }
                    }
                    else -> append(msg.role.name).append(": ").appendLine(msg.content)
                }
            }
        }
        val summaryPrompt =
            "Summarize the core points of our conversation so far in less than $wordLimit words, " +
                "ensuring no important context is lost.\n\n$transcript"
        val outcome = sessionManager.generateResponse(
            summaryPrompt,
            ephemeral = true,
            maxOutputTokens = availableSummaryTokens,
            thinkingEffort = ThinkingEffort.Off,
        )
        val summary = (outcome as? LlmResult.Success)?.value?.trim().orEmpty()
        if (summary.isBlank()) {
            return fallbackCompaction(sessionManager, backend, estimatedTokens)
        }
        val compactedHistory = listOf(
            LlmMessage(LlmRole.User, "Here is a summary of our past conversation for context:"),
            LlmMessage(LlmRole.Model, summary),
        )
        sessionManager.replaceHistory(compactedHistory)
        val tokensAfter = DefaultLlmSessionManager.estimateTokenCount(
            sessionManager.systemInstruction,
            compactedHistory,
        )
        return CompactionResult(
            compacted = true,
            strategy = CompactionStrategy.Summarization,
            tokensBefore = estimatedTokens,
            tokensAfter = tokensAfter,
        )
    }

    private suspend fun fallbackCompaction(
        sessionManager: LlmSessionManager,
        backend: LlmRuntimeBackend,
        estimatedTokens: Int,
    ): CompactionResult =
        fallback?.compactIfNeeded(sessionManager, backend, force = true)
            ?: CompactionResult(compacted = false, tokensBefore = estimatedTokens, tokensAfter = estimatedTokens)

    private companion object {
        const val WORD_TO_TOKEN_RATIO = 0.75
        const val MIN_SUMMARY_WORD_LIMIT = 50
        const val MAX_SUMMARY_WORD_LIMIT = 1000
        const val SUMMARY_PROMPT_OVERHEAD_TOKENS = 64
        const val MIN_SUMMARY_OUTPUT_TOKENS = 64
        const val MIN_TOKENS_LEFT_FOR_SUMMARIZATION = SUMMARY_PROMPT_OVERHEAD_TOKENS + MIN_SUMMARY_OUTPUT_TOKENS
        const val MAX_SUMMARY_OUTPUT_TOKENS = 1350
    }
}

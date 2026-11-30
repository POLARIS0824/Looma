package com.example.looma.data.assistant.sessions

internal enum class CompactionStrategy {
    Summarization,
    Truncation,
}

internal data class CompactionResult(
    val compacted: Boolean,
    val strategy: CompactionStrategy? = null,
    val tokensBefore: Int = 0,
    val tokensAfter: Int = 0,
)

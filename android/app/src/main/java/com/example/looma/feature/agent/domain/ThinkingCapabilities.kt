package com.example.looma.feature.agent.domain

sealed interface GeminiThinking {
    data class Level(val level: String, val includeThoughts: Boolean) : GeminiThinking

    data class Budget(val budget: Int, val includeThoughts: Boolean) : GeminiThinking

    data object ZeroBudget : GeminiThinking
}

object ThinkingCapabilities {
    fun effortsFor(protocol: ProviderProtocol, modelId: String): List<ThinkingEffort> =
        if (supportsThinking(protocol, modelId)) ThinkingEffort.entries else listOf(ThinkingEffort.OFF)

    fun clampEffort(effort: ThinkingEffort?, available: List<ThinkingEffort>): ThinkingEffort {
        if (available.isEmpty()) return ThinkingEffort.OFF
        if (effort != null && effort in available) return effort
        if (effort != null) return available.lastOrNull { it <= effort } ?: available.first()
        return available.first()
    }

    fun supportsThinking(protocol: ProviderProtocol, modelId: String): Boolean {
        val normalized = normalize(modelId)
        if (normalized.isEmpty()) return false
        return when (protocol) {
            ProviderProtocol.GEMINI_CONTENT ->
                isGeminiThinkingModel(normalized) ||
                    "thinking" in normalized ||
                    "reason" in normalized
            ProviderProtocol.ANTHROPIC_MESSAGES ->
                isClaudeThinkingModel(normalized) || "thinking" in normalized
            ProviderProtocol.OPENAI_CHAT ->
                normalized.startsWith("gpt-5") ||
                    isOpenAiOSeries(normalized) ||
                    normalized.startsWith("deepseek") ||
                    normalized.startsWith("kimi") ||
                    normalized.startsWith("qwen3") ||
                    normalized.startsWith("qwq") ||
                    normalized.startsWith("glm-") ||
                    isClaudeThinkingModel(normalized) ||
                    isGeminiThinkingModel(normalized) ||
                    "thinking" in normalized ||
                    "reasoner" in normalized ||
                    "-r1" in normalized
        }
    }

    fun geminiThinking(modelId: String, effort: ThinkingEffort): GeminiThinking {
        val normalized = normalize(modelId)
        if (normalized.startsWith("gemini-2.5")) {
            val budget = when (effort) {
                ThinkingEffort.OFF -> return GeminiThinking.ZeroBudget
                ThinkingEffort.LOW -> 1024
                ThinkingEffort.MEDIUM -> 8192
                ThinkingEffort.HIGH -> 24576
            }
            return GeminiThinking.Budget(budget = budget, includeThoughts = true)
        }
        if (normalized.startsWith("gemma-4")) {
            return when (effort) {
                ThinkingEffort.OFF -> GeminiThinking.ZeroBudget
                ThinkingEffort.LOW -> GeminiThinking.Level("LOW", includeThoughts = true)
                ThinkingEffort.MEDIUM -> GeminiThinking.Level("MEDIUM", includeThoughts = true)
                ThinkingEffort.HIGH -> GeminiThinking.Level("HIGH", includeThoughts = true)
            }
        }
        return when (effort) {
            ThinkingEffort.OFF -> GeminiThinking.Level("LOW", includeThoughts = false)
            ThinkingEffort.LOW -> GeminiThinking.Level("LOW", includeThoughts = true)
            ThinkingEffort.MEDIUM -> GeminiThinking.Level("MEDIUM", includeThoughts = true)
            ThinkingEffort.HIGH -> GeminiThinking.Level("HIGH", includeThoughts = true)
        }
    }

    fun openAiOffReasoningEffort(modelId: String): String {
        val normalized = normalize(modelId)
        return when {
            isOpenAiOSeries(normalized) -> "low"
            normalized == "gpt-5" || normalized.startsWith("gpt-5-") -> "minimal"
            normalized.startsWith("gemini-3") || normalized.startsWith("gemini-4") -> "low"
            normalized.startsWith("deepseek") -> "none"
            else -> "none"
        }
    }

    private fun normalize(modelId: String): String =
        modelId.trim().lowercase().substringAfterLast('/').removePrefix("models/")

    private fun isGeminiThinkingModel(normalized: String): Boolean =
        normalized.startsWith("gemini-2.5") ||
            normalized.startsWith("gemini-3") ||
            normalized.startsWith("gemini-4") ||
            normalized.startsWith("gemma-4")

    private fun isClaudeThinkingModel(normalized: String): Boolean {
        if (!normalized.startsWith("claude-")) return false
        val rest = normalized.removePrefix("claude-")
        val match = Regex("""(\d+)(?:[-.](\d+))?""").find(rest) ?: return false
        val major = match.groupValues[1].toIntOrNull() ?: return false
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        return major >= 4 || (major == 3 && minor >= 7)
    }

    private fun isOpenAiOSeries(normalized: String): Boolean =
        normalized.length >= 2 && normalized[0] == 'o' && normalized[1].isDigit()
}

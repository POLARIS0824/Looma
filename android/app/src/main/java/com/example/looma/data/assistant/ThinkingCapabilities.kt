package com.example.looma.data.assistant

internal sealed interface GeminiThinking {
    data class Level(val level: String, val includeThoughts: Boolean) : GeminiThinking
    data object ZeroBudget : GeminiThinking
}

internal object ThinkingCapabilities {
    fun clampEffort(model: AnswerModel, effort: ThinkingEffort?): ThinkingEffort {
        if (effort != null && effort in model.efforts) return effort
        if (effort != null) {
            return model.efforts.lastOrNull { it <= effort }
                ?: model.efforts.firstOrNull()
                ?: model.defaultEffort
        }
        return model.defaultEffort
    }

    fun effortsForApiModel(provider: ApiProvider, modelId: String): List<ThinkingEffort> =
        if (supportsThinking(provider, modelId)) ThinkingEffort.entries else listOf(ThinkingEffort.Off)

    fun supportsThinking(provider: ApiProvider, modelId: String): Boolean {
        val normalized = modelId.trim().lowercase()
        if (normalized.isEmpty()) return false
        return when (provider) {
            ApiProvider.Gemini ->
                isLevelOnlyGemini(normalized) ||
                    normalized.startsWith("gemma-4") ||
                    "thinking" in normalized ||
                    "reason" in normalized
            ApiProvider.Anthropic ->
                normalized.startsWith("claude-3-7") ||
                    normalized.startsWith("claude-3.7") ||
                    normalized.startsWith("claude-4") ||
                    normalized.startsWith("claude-sonnet-4") ||
                    normalized.startsWith("claude-opus-4") ||
                    normalized.startsWith("claude-haiku-4") ||
                    "thinking" in normalized
            ApiProvider.OpenAiCompatible, ApiProvider.Custom ->
                normalized.startsWith("gpt-5") ||
                    isOpenAiOSeries(normalized) ||
                    normalized.startsWith("deepseek-reasoner") ||
                    normalized.startsWith("deepseek-r1") ||
                    normalized.startsWith("qwen3") ||
                    normalized.startsWith("qwq") ||
                    isLevelOnlyGemini(normalized) ||
                    normalized.startsWith("claude-sonnet-4") ||
                    normalized.startsWith("claude-opus-4") ||
                    normalized.startsWith("claude-haiku-4") ||
                    "thinking" in normalized ||
                    "reasoner" in normalized ||
                    "-r1" in normalized
        }
    }

    fun geminiThinking(modelId: String, effort: ThinkingEffort): GeminiThinking {
        val normalized = modelId.trim().lowercase().removePrefix("models/")
        return when (effort) {
            ThinkingEffort.Low -> GeminiThinking.Level("LOW", includeThoughts = true)
            ThinkingEffort.Medium -> GeminiThinking.Level("MEDIUM", includeThoughts = true)
            ThinkingEffort.High -> GeminiThinking.Level("HIGH", includeThoughts = true)
            ThinkingEffort.Off ->
                if (normalized.startsWith("gemini-4")) {
                    GeminiThinking.Level("LOW", includeThoughts = false)
                } else {
                    GeminiThinking.ZeroBudget
                }
        }
    }

    fun openAiOffReasoningEffort(modelId: String): String {
        val normalized = modelId.trim().lowercase()
        return when {
            isOpenAiOSeries(normalized) -> "low"
            normalized == "gpt-5" || normalized.startsWith("gpt-5-") -> "minimal"
            normalized.startsWith("gemini-4") -> "low"
            else -> "none"
        }
    }

    private fun isLevelOnlyGemini(normalized: String): Boolean =
        normalized.startsWith("gemini-3") || normalized.startsWith("gemini-4")

    private fun isOpenAiOSeries(normalized: String): Boolean =
        normalized.length >= 2 && normalized[0] == 'o' && normalized[1].isDigit()
}

package com.example.looma.data.assistant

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
                normalized.startsWith("gemini-3") ||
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
                    normalized.startsWith("o4") ||
                    normalized.startsWith("deepseek-reasoner") ||
                    normalized.startsWith("deepseek-r1") ||
                    normalized.startsWith("qwen3") ||
                    normalized.startsWith("qwq") ||
                    normalized.startsWith("gemini-3") ||
                    normalized.startsWith("claude-sonnet-4") ||
                    normalized.startsWith("claude-opus-4") ||
                    normalized.startsWith("claude-haiku-4") ||
                    "thinking" in normalized ||
                    "reasoner" in normalized ||
                    "-r1" in normalized
        }
    }
}

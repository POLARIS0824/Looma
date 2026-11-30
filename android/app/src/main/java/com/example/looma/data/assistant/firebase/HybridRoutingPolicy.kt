package com.example.looma.data.assistant.firebase

import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.RouteReason

internal enum class RouteTarget { OnDevice, Cloud }

internal data class RouteDecision(val target: RouteTarget, val reason: RouteReason? = null)

internal data class RouteSignals(
    val online: Boolean,
    val nanoReady: Boolean,
    val question: String,
    val questionTokens: Int,
    val conversationUsesCloud: Boolean,
)

internal object HybridRoutingPolicy {
    const val CLOUD_MODEL = "gemini-4-hydrogen"
    const val NANO_MAX_INPUT_TOKENS = 4_000
    const val NANO_PROMPT_BUDGET_TOKENS = 3_000
    const val NANO_MAX_OUTPUT_TOKENS = 256
    const val NANO_MAX_QUESTION_TOKENS = 400
    private const val SUPPORTED_SCRIPT_RATIO = 0.8

    fun decide(signals: RouteSignals): RouteDecision = when {
        !signals.nanoReady -> RouteDecision(RouteTarget.Cloud, RouteReason.OnDeviceUnavailable)
        !signals.online -> RouteDecision(RouteTarget.OnDevice, RouteReason.Offline)
        signals.conversationUsesCloud -> RouteDecision(RouteTarget.Cloud, RouteReason.ConversationUsesCloud)
        !isNanoLanguage(signals.question) -> RouteDecision(RouteTarget.Cloud, RouteReason.Language)
        signals.questionTokens > NANO_MAX_QUESTION_TOKENS -> RouteDecision(RouteTarget.Cloud, RouteReason.ContextTooLong)
        else -> RouteDecision(RouteTarget.OnDevice)
    }

    fun escalationFor(error: LlmError): RouteReason? = when (error) {
        LlmError.OnDeviceBusy -> RouteReason.OnDeviceBusy
        LlmError.ContextTooLong -> RouteReason.ContextTooLong
        LlmError.OnDeviceUnavailable -> RouteReason.OnDeviceUnavailable
        else -> null
    }

    fun degradationFor(error: LlmError): RouteReason? = when (error) {
        LlmError.Offline -> RouteReason.Offline
        LlmError.QuotaExceeded -> RouteReason.CloudQuota
        LlmError.AppCheckFailed -> RouteReason.CloudAppCheck
        else -> null
    }

    fun isNanoLanguage(text: String): Boolean {
        var letters = 0
        var supported = 0
        for (ch in text) {
            if (!ch.isLetter()) continue
            letters++
            val block = Character.UnicodeBlock.of(ch)
            if (
                ch.code < 0x250 ||
                block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
                block == Character.UnicodeBlock.HANGUL_JAMO ||
                block == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO
            ) {
                supported++
            }
        }
        return letters == 0 || supported >= letters * SUPPORTED_SCRIPT_RATIO
    }
}

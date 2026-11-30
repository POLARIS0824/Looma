package com.example.looma.data.assistant.firebase

import com.example.looma.data.assistant.runtime.LlmError
import com.google.firebase.ai.type.FinishReason
import com.google.firebase.ai.type.FirebaseAIOnDeviceNotAvailableException
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseStoppedException
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException

@OptIn(PublicPreviewAPI::class)
internal fun Throwable.toLlmError(): LlmError {
    if (this is ResponseStoppedException) {
        return when (val reason = response.candidates.firstOrNull()?.finishReason) {
            FinishReason.MALFORMED_FUNCTION_CALL ->
                LlmError.Failed("Model produced a malformed tool call. Please try again.")
            FinishReason.MAX_TOKENS ->
                LlmError.Failed("Response stopped because the maximum token limit was reached.")
            FinishReason.SAFETY,
            FinishReason.RECITATION,
            FinishReason.BLOCKLIST,
            FinishReason.PROHIBITED_CONTENT,
            FinishReason.SPII ->
                LlmError.Failed("Response was blocked by safety filters ($reason).")
            else -> LlmError.Failed("Response stopped unexpectedly (${reason ?: "unknown"}).")
        }
    }
    val text = generateSequence(this) { it.cause }.mapNotNull { it.message }.joinToString(" ").lowercase()
    return when {
        this is FirebaseAIOnDeviceNotAvailableException -> LlmError.OnDeviceUnavailable
        "busy" in text -> LlmError.OnDeviceBusy
        "token" in text && ("limit" in text || "exceed" in text || "too long" in text) -> LlmError.ContextTooLong
        this is QuotaExceededException -> LlmError.QuotaExceeded
        this is UnknownHostException || this is ConnectException -> LlmError.Offline
        this is IOException && "network" in text -> LlmError.Offline
        "app check" in text || "appcheck" in text -> LlmError.AppCheckFailed
        "quota" in text || "resource_exhausted" in text -> LlmError.QuotaExceeded
        "offline" in text || "unable to resolve host" in text -> LlmError.Offline
        "on-device" in text || "ondevice" in text || "background" in text -> LlmError.OnDeviceUnavailable
        else -> LlmError.Failed(message)
    }
}

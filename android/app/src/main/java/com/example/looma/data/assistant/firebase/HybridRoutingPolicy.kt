package com.example.looma.data.assistant.firebase

import com.example.looma.data.assistant.InferenceOrigin
import com.example.looma.data.assistant.InferenceRoute

internal object HybridRoutingPolicy {
    const val CLOUD_FALLBACK_MODEL = "gemini-4-hydrogen"
    const val ON_DEVICE_CHAR_BUDGET = 10_000
    const val CLOUD_CHAR_BUDGET = 24_000

    fun resolveEffectiveRoute(
        requested: InferenceRoute?,
        multiStep: Boolean,
        promptChars: Int,
        onDeviceReady: Boolean = true,
        hasTools: Boolean = false,
    ): InferenceRoute = when (requested) {
        InferenceRoute.OnDeviceOnly -> InferenceRoute.OnDeviceOnly
        InferenceRoute.CloudOnly -> InferenceRoute.CloudOnly
        InferenceRoute.PreferCloud -> InferenceRoute.PreferCloud
        null -> InferenceRoute.PreferCloud
        InferenceRoute.PreferOnDevice ->
            if (!onDeviceReady || hasTools) {
                InferenceRoute.CloudOnly
            } else if (multiStep || promptChars > ON_DEVICE_CHAR_BUDGET) {
                InferenceRoute.PreferCloud
            } else {
                InferenceRoute.PreferOnDevice
            }
    }

    fun contextBudgetFor(route: InferenceRoute?, multiStep: Boolean): Int = when (route) {
        InferenceRoute.OnDeviceOnly -> ON_DEVICE_CHAR_BUDGET
        InferenceRoute.CloudOnly, InferenceRoute.PreferCloud, null -> CLOUD_CHAR_BUDGET
        InferenceRoute.PreferOnDevice ->
            if (multiStep) CLOUD_CHAR_BUDGET else ON_DEVICE_CHAR_BUDGET
    }

    fun evaluateFallback(
        requested: InferenceRoute,
        effective: InferenceRoute,
        actualOrigin: InferenceOrigin,
        multiStep: Boolean,
        promptChars: Int,
        onDeviceReady: Boolean = true,
        hasTools: Boolean = false,
    ): Pair<Boolean, String?> = when {
        requested == InferenceRoute.PreferOnDevice && actualOrigin == InferenceOrigin.Cloud -> {
            val reason = when {
                !onDeviceReady -> "on_device_unavailable"
                hasTools -> "tools_unsupported_on_device"
                effective == InferenceRoute.PreferCloud && promptChars > ON_DEVICE_CHAR_BUDGET -> "context_limit"
                effective == InferenceRoute.PreferCloud && multiStep -> "multi_step"
                else -> "on_device_fallback"
            }
            true to reason
        }
        requested == InferenceRoute.PreferCloud && actualOrigin == InferenceOrigin.OnDevice ->
            true to "cloud_fallback"
        else -> false to null
    }
}

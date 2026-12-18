package com.example.looma.feature.agent.domain

import java.net.URI

enum class AgentConfigError {
    BASE_URL_REQUIRED,
    BASE_URL_HTTPS_REQUIRED,
    BASE_URL_INVALID,
    BASE_URL_HAS_ENDPOINT,
    MODEL_REQUIRED,
    MODEL_INVALID,
    API_KEY_REQUIRED,
    API_KEY_TOO_LONG,
    STORAGE_ERROR,
}

sealed interface AgentConfigValidation {
    data class Valid(val baseUrl: String, val model: String) : AgentConfigValidation

    data class Invalid(val error: AgentConfigError) : AgentConfigValidation
}

object AgentConfigValidator {
    const val MAX_BASE_URL_LENGTH = 2048
    const val MAX_MODEL_LENGTH = 200
    const val MAX_API_KEY_LENGTH = 8192

    fun validate(baseUrlInput: String, modelInput: String): AgentConfigValidation {
        val rawUrl = baseUrlInput.trim()
        if (rawUrl.isEmpty()) return AgentConfigValidation.Invalid(AgentConfigError.BASE_URL_REQUIRED)
        if (rawUrl.length > MAX_BASE_URL_LENGTH) {
            return AgentConfigValidation.Invalid(AgentConfigError.BASE_URL_INVALID)
        }
        val uri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            return AgentConfigValidation.Invalid(AgentConfigError.BASE_URL_INVALID)
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            val error = if (uri.scheme.equals("http", ignoreCase = true)) {
                AgentConfigError.BASE_URL_HTTPS_REQUIRED
            } else {
                AgentConfigError.BASE_URL_INVALID
            }
            return AgentConfigValidation.Invalid(error)
        }
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return AgentConfigValidation.Invalid(AgentConfigError.BASE_URL_INVALID)
        }
        val path = uri.rawPath.orEmpty().trimEnd('/')
        if (path.endsWith("/chat/completions", ignoreCase = true)) {
            return AgentConfigValidation.Invalid(AgentConfigError.BASE_URL_HAS_ENDPOINT)
        }
        val normalizedUrl = "https://${uri.rawAuthority}$path"

        val model = modelInput.trim()
        if (model.isEmpty()) return AgentConfigValidation.Invalid(AgentConfigError.MODEL_REQUIRED)
        if (model.length > MAX_MODEL_LENGTH || model.any { it.isWhitespace() || it.isISOControl() }) {
            return AgentConfigValidation.Invalid(AgentConfigError.MODEL_INVALID)
        }
        return AgentConfigValidation.Valid(baseUrl = normalizedUrl, model = model)
    }

    fun apiKeyError(apiKeyInput: String): AgentConfigError? {
        val key = apiKeyInput.trim()
        if (key.isEmpty()) return AgentConfigError.API_KEY_REQUIRED
        if (key.length > MAX_API_KEY_LENGTH) return AgentConfigError.API_KEY_TOO_LONG
        return null
    }
}

internal class AgentCredentials(
    val baseUrl: String,
    val model: String,
    val apiKey: String,
) {
    override fun toString(): String = "AgentCredentials(baseUrl=$baseUrl, model=$model, apiKey=redacted)"
}

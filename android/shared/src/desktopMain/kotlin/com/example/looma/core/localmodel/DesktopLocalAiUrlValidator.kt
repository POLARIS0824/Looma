package com.example.looma.core.localmodel

import java.net.URI

object DesktopLocalAiUrlValidator {
    const val MAX_BASE_URL_LENGTH = 2048

    fun validateBaseUrl(input: String, label: String = "Base URL"): Result<String> {
        val raw = input.trim()
        if (raw.isEmpty()) {
            return Result.failure(IllegalArgumentException("$label is required"))
        }
        if (raw.length > MAX_BASE_URL_LENGTH) {
            return Result.failure(IllegalArgumentException("$label is too long"))
        }
        val uri = try {
            URI(raw)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("$label is not a valid URL"))
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            return Result.failure(
                IllegalArgumentException("$label must use https:// (or http:// for localhost)"),
            )
        }
        val host = uri.host
        if (host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return Result.failure(
                IllegalArgumentException("$label must be a valid URL without credentials, query, or fragment"),
            )
        }
        if (scheme == "http" && !isLoopbackHost(host)) {
            return Result.failure(
                IllegalArgumentException("$label must use https:// for non-loopback hosts"),
            )
        }
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return Result.success("$scheme://${uri.rawAuthority}$path")
    }

    fun isValidBaseUrl(input: String): Boolean = validateBaseUrl(input).isSuccess

    private fun isLoopbackHost(host: String): Boolean {
        val normalized = host.removeSurrounding("[", "]").lowercase()
        return normalized == "localhost" || normalized == "127.0.0.1" || normalized == "::1"
    }
}

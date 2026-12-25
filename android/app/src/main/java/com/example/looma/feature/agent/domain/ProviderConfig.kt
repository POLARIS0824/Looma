package com.example.looma.feature.agent.domain

import java.net.URI

enum class ProviderProtocol {
    OPENAI_CHAT,
    ANTHROPIC_MESSAGES,
    GEMINI_CONTENT,
}

enum class ProviderPreset(
    val protocol: ProviderProtocol,
    val defaultBaseUrl: String,
) {
    OPENAI(ProviderProtocol.OPENAI_CHAT, "https://api.openai.com/v1"),
    ANTHROPIC(ProviderProtocol.ANTHROPIC_MESSAGES, "https://api.anthropic.com"),
    GEMINI(ProviderProtocol.GEMINI_CONTENT, "https://generativelanguage.googleapis.com"),
    DEEPSEEK(ProviderProtocol.OPENAI_CHAT, "https://api.deepseek.com"),
    OPENROUTER(ProviderProtocol.OPENAI_CHAT, "https://openrouter.ai/api/v1"),
    OPENCODE_GO(ProviderProtocol.OPENAI_CHAT, "https://opencode.ai/inference/go/openai/v1"),
    CUSTOM(ProviderProtocol.OPENAI_CHAT, ""),
    ;

    val selectableProtocol: Boolean get() = this == CUSTOM
}

enum class ThinkingEffort {
    OFF,
    LOW,
    MEDIUM,
    HIGH,
}

enum class ConnectionStatus {
    UNCHECKED,
    CHECKING,
    OK,
    FAILED,
}

data class ProviderModel(
    val id: String,
    val enabled: Boolean,
)

data class ProviderConnection(
    val id: String,
    val name: String,
    val preset: ProviderPreset,
    val protocol: ProviderProtocol = preset.protocol,
    val baseUrl: String,
    val apiKey: String,
    val models: List<ProviderModel> = emptyList(),
    val status: ConnectionStatus = ConnectionStatus.UNCHECKED,
    val keyUnavailable: Boolean = false,
) {
    val enabledModels: List<ProviderModel> get() = models.filter { it.enabled }

    fun effectiveBaseUrl(): String = baseUrl.trim().ifEmpty { preset.defaultBaseUrl }.trimEnd('/')

    override fun toString(): String =
        "ProviderConnection(id=$id, name=$name, preset=$preset, baseUrl=${effectiveBaseUrl()}, apiKey=redacted)"
}

const val ON_DEVICE_CONNECTION_ID = "on_device"

data class AgentModelChoice(
    val connectionId: String,
    val modelId: String,
    val effort: ThinkingEffort = ThinkingEffort.OFF,
) {
    val isLocal: Boolean get() = connectionId == ON_DEVICE_CONNECTION_ID
}

sealed interface AgentModelLabel {
    data object OnDevice : AgentModelLabel
    data object ImportedModel : AgentModelLabel
    data class Text(val value: String) : AgentModelLabel
}

data class AgentModelOption(
    val connectionId: String,
    val connectionName: String,
    val preset: ProviderPreset?,
    val modelId: String,
    val displayName: String = modelId,
    val efforts: List<ThinkingEffort>,
    val isLocal: Boolean = connectionId == ON_DEVICE_CONNECTION_ID,
) {
    val key: String get() = "$connectionId/$modelId"

    val connectionLabel: AgentModelLabel
        get() = if (isLocal) AgentModelLabel.OnDevice else AgentModelLabel.Text(connectionName)

    val displayLabel: AgentModelLabel
        get() = if (isLocal && displayName.isBlank()) {
            AgentModelLabel.ImportedModel
        } else {
            AgentModelLabel.Text(displayName)
        }
}

enum class AgentConfigError {
    BASE_URL_REQUIRED,
    BASE_URL_HTTPS_REQUIRED,
    BASE_URL_INVALID,
    BASE_URL_HAS_ENDPOINT,
    NAME_REQUIRED,
    NAME_INVALID,
    MODEL_REQUIRED,
    MODEL_INVALID,
    API_KEY_TOO_LONG,
    STORAGE_ERROR,
}

object AgentConfigValidator {
    const val MAX_BASE_URL_LENGTH = 2048
    const val MAX_NAME_LENGTH = 80
    const val MAX_MODEL_LENGTH = 200
    const val MAX_API_KEY_LENGTH = 8192

    fun normalizeBaseUrl(input: String): Pair<String?, AgentConfigError?> {
        val raw = input.trim()
        if (raw.isEmpty()) return null to AgentConfigError.BASE_URL_REQUIRED
        if (raw.length > MAX_BASE_URL_LENGTH) return null to AgentConfigError.BASE_URL_INVALID
        val uri = try {
            URI(raw)
        } catch (_: Exception) {
            return null to AgentConfigError.BASE_URL_INVALID
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            val error = if (uri.scheme.equals("http", ignoreCase = true)) {
                AgentConfigError.BASE_URL_HTTPS_REQUIRED
            } else {
                AgentConfigError.BASE_URL_INVALID
            }
            return null to error
        }
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return null to AgentConfigError.BASE_URL_INVALID
        }
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val lowerPath = path.lowercase()
        if (
            lowerPath.endsWith("/chat/completions") ||
            lowerPath.endsWith("/messages") ||
            lowerPath.endsWith("/models") ||
            lowerPath.endsWith(":generatecontent") ||
            lowerPath.endsWith(":streamgeneratecontent")
        ) {
            return null to AgentConfigError.BASE_URL_HAS_ENDPOINT
        }
        return "https://${uri.rawAuthority}$path" to null
    }

    fun nameError(input: String): AgentConfigError? {
        val name = input.trim()
        if (name.isEmpty()) return AgentConfigError.NAME_REQUIRED
        if (name.length > MAX_NAME_LENGTH || name.any { it.isISOControl() }) return AgentConfigError.NAME_INVALID
        return null
    }

    fun modelIdError(input: String): AgentConfigError? {
        val model = input.trim()
        if (model.isEmpty()) return AgentConfigError.MODEL_REQUIRED
        if (model.length > MAX_MODEL_LENGTH || model.any { it.isWhitespace() || it.isISOControl() }) {
            return AgentConfigError.MODEL_INVALID
        }
        return null
    }

    fun apiKeyError(input: String): AgentConfigError? {
        val key = input.trim()
        if (key.length > MAX_API_KEY_LENGTH) return AgentConfigError.API_KEY_TOO_LONG
        return null
    }
}

package com.example.looma.core.localmodel

import kotlinx.coroutines.flow.StateFlow

data class LocalHttpInferenceConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelIdOverride: String = "",
    val thinkingModels: String = "",
) {
    val isConfigured: Boolean
        get() = baseUrl.trim().isNotEmpty()

    val resolvedModelId: String
        get() = modelIdOverride.trim().ifEmpty { DEFAULT_MODEL_ID }

    companion object {
        const val DEFAULT_MODEL_ID = "local-model"
    }
}

data class LocalHttpEmbeddingConfig(
    val baseUrl: String = "",
    val modelId: String = "",
    val apiKey: String = "",
    val dimensions: Int = EmbeddingRuntime.DIMENSIONS,
) {
    val isConfigured: Boolean
        get() = baseUrl.trim().isNotEmpty() && modelId.trim().isNotEmpty()
}

data class LocalHttpAiSettings(
    val inference: LocalHttpInferenceConfig = LocalHttpInferenceConfig(),
    val embedding: LocalHttpEmbeddingConfig = LocalHttpEmbeddingConfig(),
)

data class LocalHttpEmbeddingTestResult(
    val dimensions: Int,
    val message: String,
)

interface LocalHttpAiSettingsPort {
    val settings: StateFlow<LocalHttpAiSettings>

    fun currentSettings(): LocalHttpAiSettings = settings.value

    suspend fun saveInference(config: LocalHttpInferenceConfig)

    suspend fun saveEmbedding(config: LocalHttpEmbeddingConfig)

    suspend fun testInference(config: LocalHttpInferenceConfig): Result<String>

    suspend fun testEmbedding(config: LocalHttpEmbeddingConfig): Result<LocalHttpEmbeddingTestResult>
}

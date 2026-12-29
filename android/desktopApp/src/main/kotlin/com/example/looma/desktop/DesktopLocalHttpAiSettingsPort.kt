package com.example.looma.desktop

import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalHttpAiSettings
import com.example.looma.core.localmodel.LocalHttpAiSettingsPort
import com.example.looma.core.localmodel.LocalHttpEmbeddingConfig
import com.example.looma.core.localmodel.LocalHttpEmbeddingTestResult
import com.example.looma.core.localmodel.LocalHttpInferenceConfig
import com.example.looma.feature.agent.data.local.DesktopLocalAiConnectionTester
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceConfig
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class DesktopLocalHttpAiSettingsPort(
    private val preferences: DesktopLocalAiPreferences,
    private val httpClient: HttpClient,
    scope: CoroutineScope,
) : LocalHttpAiSettingsPort {
    override val settings: StateFlow<LocalHttpAiSettings> = preferences.settings
        .map { it.toLocalHttpAiSettings() }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = preferences.currentSettings().toLocalHttpAiSettings(),
        )

    override fun currentSettings(): LocalHttpAiSettings =
        preferences.currentSettings().toLocalHttpAiSettings()

    override suspend fun saveInference(config: LocalHttpInferenceConfig) {
        val current = preferences.currentSettings()
        preferences.save(
            current.copy(
                inferenceBaseUrl = config.baseUrl,
                inferenceApiKey = config.apiKey,
                inferenceModelIdOverride = config.modelIdOverride,
                inferenceThinkingModels = config.thinkingModels,
            ),
        )
    }

    override suspend fun saveEmbedding(config: LocalHttpEmbeddingConfig) {
        val current = preferences.currentSettings()
        preferences.save(
            current.copy(
                embeddingBaseUrl = config.baseUrl,
                embeddingModelId = config.modelId,
                embeddingApiKey = config.apiKey,
                embeddingDimensions = config.dimensions.takeIf { it > 0 } ?: EmbeddingRuntime.DIMENSIONS,
            ),
        )
    }

    override suspend fun testInference(config: LocalHttpInferenceConfig): Result<String> {
        val inferenceConfig = DesktopLocalInferenceConfig(
            baseUrl = config.baseUrl.trim(),
            apiKey = config.apiKey.trim(),
            modelIdOverride = config.modelIdOverride.trim().ifEmpty { null },
        )
        return DesktopLocalAiConnectionTester.testInference(httpClient, inferenceConfig)
    }

    override suspend fun testEmbedding(config: LocalHttpEmbeddingConfig): Result<LocalHttpEmbeddingTestResult> {
        val embeddingConfig = DesktopEmbeddingConfig(
            baseUrl = config.baseUrl.trim(),
            modelId = config.modelId.trim(),
            apiKey = config.apiKey.trim(),
            dimensions = config.dimensions.takeIf { it > 0 } ?: EmbeddingRuntime.DIMENSIONS,
        )
        return DesktopLocalAiConnectionTester.testEmbedding(httpClient, embeddingConfig)
            .map { check ->
                LocalHttpEmbeddingTestResult(
                    dimensions = check.dimensions,
                    message = check.message,
                )
            }
    }
}

internal fun DesktopLocalAiSettings.toLocalHttpAiSettings(): LocalHttpAiSettings = LocalHttpAiSettings(
    inference = LocalHttpInferenceConfig(
        baseUrl = inferenceBaseUrl,
        apiKey = inferenceApiKey,
        modelIdOverride = inferenceModelIdOverride,
        thinkingModels = inferenceThinkingModels,
    ),
    embedding = LocalHttpEmbeddingConfig(
        baseUrl = embeddingBaseUrl,
        modelId = embeddingModelId,
        apiKey = embeddingApiKey,
        dimensions = embeddingDimensions,
    ),
)

package com.example.looma.desktop

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.core.localmodel.DesktopLocalAiUrlValidator
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.security.CredentialCipher
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceConfig
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class DesktopLocalAiSettings(
    val inferenceBaseUrl: String = "",
    val inferenceApiKey: String = "",
    val inferenceModelIdOverride: String = "",
    val inferenceThinkingModels: String = "",
    val embeddingBaseUrl: String = "",
    val embeddingModelId: String = "",
    val embeddingApiKey: String = "",
    val embeddingDimensions: Int = EmbeddingRuntime.DIMENSIONS,
) {
    fun toLocalInferenceConfig(): DesktopLocalInferenceConfig? {
        val url = inferenceBaseUrl.trim()
        if (url.isEmpty()) return null
        val thinking = inferenceThinkingModels
            .split(',', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        return DesktopLocalInferenceConfig(
            baseUrl = url,
            apiKey = inferenceApiKey.trim(),
            modelIdOverride = inferenceModelIdOverride.trim().ifEmpty { null },
            thinkingModels = thinking,
        )
    }

    fun toEmbeddingConfig(): DesktopEmbeddingConfig? {
        val url = embeddingBaseUrl.trim()
        val model = embeddingModelId.trim()
        if (url.isEmpty() || model.isEmpty()) return null
        return DesktopEmbeddingConfig(
            baseUrl = url,
            modelId = model,
            apiKey = embeddingApiKey.trim(),
            dimensions = embeddingDimensions.takeIf { it > 0 } ?: EmbeddingRuntime.DIMENSIONS,
        )
    }
}

class DesktopLocalAiPreferences(
    appPaths: AppPaths,
    scope: CoroutineScope,
) {
    private val dataStore: DataStore<Preferences> = LoomaPreferencesDataStore.getOrCreate(appPaths, STORE_NAME)
    private val mutableSettings = MutableStateFlow(DesktopLocalAiSettings())
    private val embeddingChangedListeners = CopyOnWriteArrayList<suspend () -> Unit>()
    private val writeVersion = AtomicLong(0L)
    val settings: StateFlow<DesktopLocalAiSettings> = mutableSettings.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            loadInitial()
        }
    }

    fun addOnEmbeddingSettingsChangedListener(listener: suspend () -> Unit) {
        embeddingChangedListeners.add(listener)
    }

    fun currentSettings(): DesktopLocalAiSettings = mutableSettings.value

    suspend fun loadInitial(): DesktopLocalAiSettings = withContext(Dispatchers.IO) {
        val startVersion = writeVersion.get()
        val loaded = readSettings(
            dataStore.data
                .catch { exception ->
                    if (exception is IOException) emit(emptyPreferences()) else throw exception
                }
                .first(),
        )
        if (writeVersion.get() != startVersion) {
            return@withContext mutableSettings.value
        }
        val previous = mutableSettings.value
        mutableSettings.value = loaded
        if (embeddingConfigChanged(previous, loaded)) {
            notifyEmbeddingSettingsChanged()
        }
        loaded
    }

    suspend fun save(updated: DesktopLocalAiSettings): Unit = withContext(Dispatchers.IO) {
        val inferenceBaseUrl = updated.inferenceBaseUrl.trim().let { url ->
            if (url.isEmpty()) {
                ""
            } else {
                DesktopLocalAiUrlValidator.validateBaseUrl(url, "Inference base URL").getOrThrow()
            }
        }
        val embeddingBaseUrl = updated.embeddingBaseUrl.trim().let { url ->
            if (url.isEmpty()) {
                ""
            } else {
                DesktopLocalAiUrlValidator.validateBaseUrl(url, "Embedding base URL").getOrThrow()
            }
        }
        writeVersion.incrementAndGet()
        val previous = mutableSettings.value
        val sanitized = updated.copy(
            inferenceBaseUrl = inferenceBaseUrl,
            inferenceApiKey = updated.inferenceApiKey.trim(),
            inferenceModelIdOverride = updated.inferenceModelIdOverride.trim(),
            inferenceThinkingModels = updated.inferenceThinkingModels.trim(),
            embeddingBaseUrl = embeddingBaseUrl,
            embeddingModelId = updated.embeddingModelId.trim(),
            embeddingApiKey = updated.embeddingApiKey.trim(),
            embeddingDimensions = updated.embeddingDimensions.takeIf { it > 0 } ?: EmbeddingRuntime.DIMENSIONS,
        )
        dataStore.edit { prefs ->
            prefs[KEY_INFERENCE_BASE_URL] = sanitized.inferenceBaseUrl
            prefs[KEY_INFERENCE_MODEL_OVERRIDE] = sanitized.inferenceModelIdOverride
            prefs[KEY_INFERENCE_THINKING_MODELS] = sanitized.inferenceThinkingModels
            prefs[KEY_EMBEDDING_BASE_URL] = sanitized.embeddingBaseUrl
            prefs[KEY_EMBEDDING_MODEL_ID] = sanitized.embeddingModelId
            prefs[KEY_EMBEDDING_DIMENSIONS] = sanitized.embeddingDimensions
            if (sanitized.inferenceApiKey.isBlank() && sanitized.embeddingApiKey.isBlank()) {
                prefs.remove(KEY_API_KEYS_V1)
            } else {
                prefs[KEY_API_KEYS_V1] = encryptKeys(
                    inferenceApiKey = sanitized.inferenceApiKey,
                    embeddingApiKey = sanitized.embeddingApiKey,
                )
            }
        }
        mutableSettings.value = sanitized
        if (embeddingConfigChanged(previous, sanitized)) {
            notifyEmbeddingSettingsChanged()
        }
    }

    private fun embeddingConfigChanged(
        previous: DesktopLocalAiSettings,
        next: DesktopLocalAiSettings,
    ): Boolean =
        previous.embeddingBaseUrl.trim() != next.embeddingBaseUrl.trim() ||
            previous.embeddingModelId.trim() != next.embeddingModelId.trim() ||
            previous.embeddingApiKey.trim() != next.embeddingApiKey.trim() ||
            previous.embeddingDimensions != next.embeddingDimensions

    private suspend fun notifyEmbeddingSettingsChanged() {
        for (listener in embeddingChangedListeners) {
            listener()
        }
    }

    private fun readSettings(prefs: Preferences): DesktopLocalAiSettings {
        val keys = prefs[KEY_API_KEYS_V1]?.let(::decryptKeys)
        return DesktopLocalAiSettings(
            inferenceBaseUrl = prefs[KEY_INFERENCE_BASE_URL].orEmpty(),
            inferenceApiKey = keys?.inferenceApiKey.orEmpty(),
            inferenceModelIdOverride = prefs[KEY_INFERENCE_MODEL_OVERRIDE].orEmpty(),
            inferenceThinkingModels = prefs[KEY_INFERENCE_THINKING_MODELS].orEmpty(),
            embeddingBaseUrl = prefs[KEY_EMBEDDING_BASE_URL].orEmpty(),
            embeddingModelId = prefs[KEY_EMBEDDING_MODEL_ID].orEmpty(),
            embeddingApiKey = keys?.embeddingApiKey.orEmpty(),
            embeddingDimensions = prefs[KEY_EMBEDDING_DIMENSIONS]
                ?.takeIf { it > 0 }
                ?: EmbeddingRuntime.DIMENSIONS,
        )
    }

    private fun encryptKeys(inferenceApiKey: String, embeddingApiKey: String): String {
        val payload = buildJsonObject {
            put("inferenceApiKey", inferenceApiKey)
            put("embeddingApiKey", embeddingApiKey)
        }.toString()
        return CredentialCipher.encrypt(payload, KEY_ALIAS)
    }

    private fun decryptKeys(encoded: String): DesktopLocalAiKeysPayload? {
        val plaintext = CredentialCipher.decrypt(encoded, KEY_ALIAS) ?: return null
        return try {
            val obj = json.parseToJsonElement(plaintext) as? JsonObject ?: return null
            DesktopLocalAiKeysPayload(
                inferenceApiKey = obj["inferenceApiKey"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                embeddingApiKey = obj["embeddingApiKey"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        } catch (_: Exception) {
            null
        }
    }

    private data class DesktopLocalAiKeysPayload(
        val inferenceApiKey: String = "",
        val embeddingApiKey: String = "",
    )

    companion object {
        const val STORE_NAME = "desktop_local_ai"
        private const val KEY_ALIAS = "looma.desktop_local_ai.v1"

        private val KEY_INFERENCE_BASE_URL = stringPreferencesKey("inference_base_url")
        private val KEY_INFERENCE_MODEL_OVERRIDE = stringPreferencesKey("inference_model_override")
        private val KEY_INFERENCE_THINKING_MODELS = stringPreferencesKey("inference_thinking_models")
        private val KEY_EMBEDDING_BASE_URL = stringPreferencesKey("embedding_base_url")
        private val KEY_EMBEDDING_MODEL_ID = stringPreferencesKey("embedding_model_id")
        private val KEY_EMBEDDING_DIMENSIONS = intPreferencesKey("embedding_dimensions")
        private val KEY_API_KEYS_V1 = stringPreferencesKey("api_keys_v1")

        private val json = Json { ignoreUnknownKeys = true }
    }
}

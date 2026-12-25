package com.example.looma.feature.agent.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.example.looma.core.security.CredentialCipher
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
import com.example.looma.feature.agent.domain.AgentConfigValidator
import com.example.looma.feature.agent.domain.AgentModelChoice
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import java.io.IOException
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class StoredAgentState(
    val connections: List<ProviderConnection>,
    val selection: AgentModelChoice?,
    val disabledSkills: Set<String> = emptySet(),
)

internal class AgentProviderStore(appPaths: AppPaths) {
    constructor(context: Context) : this(AppPaths(context))

    private val dataStore: DataStore<Preferences> = LoomaPreferencesDataStore.getOrCreate(appPaths, STORE_NAME)

    suspend fun load(): StoredAgentState = withContext(Dispatchers.IO) {
        val preferences = dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()
        if (preferences[KEY_CONNECTIONS_JSON].isNullOrBlank()) {
            migrateLegacy(preferences)?.let { return@withContext it }
        }
        decodeState(preferences)
    }

    suspend fun saveConnections(connections: List<ProviderConnection>) = withContext(Dispatchers.IO) {
        val connectionsJson = encodeConnections(connections)
        val keys = JSONObject()
        connections.forEach { connection ->
            if (connection.apiKey.isNotBlank()) keys.put(connection.id, connection.apiKey)
        }
        val encryptedKeys = if (keys.length() == 0) {
            null
        } else {
            CredentialCipher.encrypt(keys.toString(), KEYS_ALIAS)
        }
        dataStore.edit { preferences ->
            preferences[KEY_CONNECTIONS_JSON] = connectionsJson
            if (encryptedKeys == null) {
                preferences.remove(KEY_KEYS_ENCRYPTED)
            } else {
                preferences[KEY_KEYS_ENCRYPTED] = encryptedKeys
            }
        }
    }

    suspend fun saveSelection(selection: AgentModelChoice?) = withContext(Dispatchers.IO) {
        dataStore.edit { preferences ->
            if (selection == null) {
                preferences.remove(KEY_SELECTION_JSON)
            } else {
                preferences[KEY_SELECTION_JSON] = encodeSelection(selection)
            }
        }
    }

    suspend fun saveDisabledSkills(disabledSkills: Set<String>) = withContext(Dispatchers.IO) {
        dataStore.edit { preferences ->
            if (disabledSkills.isEmpty()) {
                preferences.remove(KEY_DISABLED_SKILLS)
            } else {
                preferences[KEY_DISABLED_SKILLS] = disabledSkills
            }
        }
    }

    private suspend fun migrateLegacy(preferences: Preferences): StoredAgentState? {
        val baseUrl = preferences[LEGACY_BASE_URL]?.trim().orEmpty()
        val model = preferences[LEGACY_MODEL]?.trim().orEmpty()
        if (baseUrl.isEmpty() || model.isEmpty()) return null
        val encryptedKey = preferences[LEGACY_API_KEY]?.takeIf { it.isNotBlank() }
        val apiKey = encryptedKey?.let { CredentialCipher.decrypt(it, LEGACY_KEY_ALIAS) }.orEmpty()
        val normalized = AgentConfigValidator.normalizeBaseUrl(baseUrl).first ?: baseUrl
        val host = runCatching { URI(normalized).host }.getOrNull()?.lowercase()?.takeIf { it.isNotBlank() }
        val preset = when {
            host == "opencode.ai" || host?.endsWith(".opencode.ai") == true -> ProviderPreset.OPENCODE_GO
            host == "api.openai.com" -> ProviderPreset.OPENAI
            host == "api.anthropic.com" -> ProviderPreset.ANTHROPIC
            host == "generativelanguage.googleapis.com" -> ProviderPreset.GEMINI
            host == "api.deepseek.com" -> ProviderPreset.DEEPSEEK
            host == "openrouter.ai" -> ProviderPreset.OPENROUTER
            else -> ProviderPreset.CUSTOM
        }
        val connectionName = when (preset) {
            ProviderPreset.OPENAI -> "OpenAI"
            ProviderPreset.ANTHROPIC -> "Anthropic"
            ProviderPreset.GEMINI -> "Gemini"
            ProviderPreset.DEEPSEEK -> "DeepSeek"
            ProviderPreset.OPENROUTER -> "OpenRouter"
            ProviderPreset.OPENCODE_GO -> "OpenCode Go"
            ProviderPreset.CUSTOM -> host ?: "Custom"
        }
        val id = UUID.randomUUID().toString()
        val connection = ProviderConnection(
            id = id,
            name = connectionName,
            preset = preset,
            protocol = preset.protocol,
            baseUrl = normalized,
            apiKey = apiKey,
            models = listOf(ProviderModel(id = model, enabled = true)),
            keyUnavailable = encryptedKey != null && apiKey.isEmpty(),
        )
        val selection = AgentModelChoice(connectionId = id, modelId = model, effort = ThinkingEffort.OFF)
        val connections = listOf(connection)
        val connectionsJson = encodeConnections(connections)
        val keys = JSONObject()
        if (apiKey.isNotBlank()) keys.put(id, apiKey)
        val encryptedKeys = if (keys.length() == 0) {
            null
        } else {
            CredentialCipher.encrypt(keys.toString(), KEYS_ALIAS)
        }
        dataStore.edit { edit ->
            edit[KEY_CONNECTIONS_JSON] = connectionsJson
            if (encryptedKeys == null) {
                edit.remove(KEY_KEYS_ENCRYPTED)
            } else {
                edit[KEY_KEYS_ENCRYPTED] = encryptedKeys
            }
            edit[KEY_SELECTION_JSON] = encodeSelection(selection)
            edit.remove(LEGACY_BASE_URL)
            edit.remove(LEGACY_MODEL)
            edit.remove(LEGACY_API_KEY)
        }
        return StoredAgentState(connections, selection)
    }

    private fun decodeState(preferences: Preferences): StoredAgentState {
        val rawConnections = preferences[KEY_CONNECTIONS_JSON]
        val keys = decodeKeys(preferences[KEY_KEYS_ENCRYPTED])
        val connections = decodeConnections(rawConnections, keys)
        val selection = decodeSelection(preferences[KEY_SELECTION_JSON])
        val disabledSkills = preferences[KEY_DISABLED_SKILLS].orEmpty()
        return StoredAgentState(
            connections = connections,
            selection = selection,
            disabledSkills = disabledSkills,
        )
    }

    private fun encodeConnections(connections: List<ProviderConnection>): String {
        val array = JSONArray()
        connections.forEach { connection ->
            val models = JSONArray()
            connection.models.forEach { model ->
                models.put(
                    JSONObject()
                        .put("id", model.id)
                        .put("enabled", model.enabled),
                )
            }
            array.put(
                JSONObject()
                    .put("id", connection.id)
                    .put("name", connection.name)
                    .put("preset", connection.preset.name)
                    .put("protocol", connection.protocol.name)
                    .put("baseUrl", connection.baseUrl)
                    .put("hasKey", connection.apiKey.isNotBlank())
                    .put("models", models),
            )
        }
        return array.toString()
    }

    private fun decodeConnections(raw: String?, keys: Map<String, String>): List<ProviderConnection> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    if (id.isBlank()) continue
                    val preset = ProviderPreset.entries.firstOrNull { it.name == item.optString("preset") }
                        ?: ProviderPreset.CUSTOM
                    val protocol = ProviderProtocol.entries.firstOrNull { it.name == item.optString("protocol") }
                        ?: preset.protocol
                    val modelsArray = item.optJSONArray("models")
                    val models = if (modelsArray == null) {
                        emptyList()
                    } else {
                        buildList(modelsArray.length()) {
                            for (j in 0 until modelsArray.length()) {
                                val modelObj = modelsArray.optJSONObject(j) ?: continue
                                val modelId = modelObj.optString("id")
                                if (modelId.isNotBlank()) {
                                    add(ProviderModel(id = modelId, enabled = modelObj.optBoolean("enabled", false)))
                                }
                            }
                        }
                    }
                    val apiKey = keys[id].orEmpty()
                    val hasKey = item.optBoolean("hasKey", false)
                    add(
                        ProviderConnection(
                            id = id,
                            name = item.optString("name"),
                            preset = preset,
                            protocol = protocol,
                            baseUrl = item.optString("baseUrl"),
                            apiKey = apiKey,
                            models = models,
                            keyUnavailable = hasKey && apiKey.isBlank(),
                        ),
                    )
                }
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    private fun decodeKeys(encoded: String?): Map<String, String> {
        if (encoded.isNullOrBlank()) return emptyMap()
        val plaintext = CredentialCipher.decrypt(encoded, KEYS_ALIAS) ?: return emptyMap()
        return try {
            val obj = JSONObject(plaintext)
            buildMap {
                val names = obj.keys()
                while (names.hasNext()) {
                    val name = names.next()
                    put(name, obj.optString(name))
                }
            }
        } catch (_: JSONException) {
            emptyMap()
        }
    }

    private fun encodeSelection(selection: AgentModelChoice): String = JSONObject()
        .put("connectionId", selection.connectionId)
        .put("modelId", selection.modelId)
        .put("effort", selection.effort.name)
        .toString()

    private fun decodeSelection(raw: String?): AgentModelChoice? {
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(raw)
            val connectionId = obj.optString("connectionId")
            val modelId = obj.optString("modelId")
            if (connectionId.isBlank() || modelId.isBlank()) return null
            val effort = ThinkingEffort.entries.firstOrNull { it.name == obj.optString("effort") }
                ?: ThinkingEffort.OFF
            AgentModelChoice(connectionId = connectionId, modelId = modelId, effort = effort)
        } catch (_: JSONException) {
            null
        }
    }

    private companion object {
        const val STORE_NAME = "looma_agent"
        const val KEYS_ALIAS = "looma_provider_keys_v1"
        const val LEGACY_KEY_ALIAS = "looma_agent_api_key_v1"

        val KEY_CONNECTIONS_JSON = stringPreferencesKey("provider_connections_json")
        val KEY_KEYS_ENCRYPTED = stringPreferencesKey("provider_keys_encrypted")
        val KEY_SELECTION_JSON = stringPreferencesKey("selected_model_json")
        val KEY_DISABLED_SKILLS = stringSetPreferencesKey("disabled_skills")

        val LEGACY_BASE_URL = stringPreferencesKey("base_url")
        val LEGACY_MODEL = stringPreferencesKey("model")
        val LEGACY_API_KEY = stringPreferencesKey("api_key_encrypted")
    }
}

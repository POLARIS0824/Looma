package com.example.looma.feature.agent.data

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
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class StoredAgentState(
    val connections: List<ProviderConnection>,
    val selection: AgentModelChoice?,
    val disabledSkills: Set<String> = emptySet(),
)

class AgentProviderStore(appPaths: AppPaths) {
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
        val keys = buildMap {
            connections.forEach { connection ->
                if (connection.apiKey.isNotBlank()) put(connection.id, connection.apiKey)
            }
        }
        val encryptedKeys = if (keys.isEmpty()) {
            null
        } else {
            CredentialCipher.encrypt(json.encodeToString(keys), KEYS_ALIAS)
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
        val keys = if (apiKey.isNotBlank()) mapOf(id to apiKey) else emptyMap()
        val encryptedKeys = if (keys.isEmpty()) {
            null
        } else {
            CredentialCipher.encrypt(json.encodeToString(keys), KEYS_ALIAS)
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
        val payload = connections.map { connection ->
            StoredConnectionDto(
                id = connection.id,
                name = connection.name,
                preset = connection.preset.name,
                protocol = connection.protocol.name,
                baseUrl = connection.baseUrl,
                hasKey = connection.apiKey.isNotBlank(),
                models = connection.models.map { StoredModelDto(id = it.id, enabled = it.enabled) },
            )
        }
        return json.encodeToString(payload)
    }

    private fun decodeConnections(raw: String?, keys: Map<String, String>): List<ProviderConnection> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val items = json.decodeFromString<List<StoredConnectionDto>>(raw)
            buildList(items.size) {
                for (item in items) {
                    val id = item.id
                    if (id.isBlank()) continue
                    val preset = ProviderPreset.entries.firstOrNull { it.name == item.preset }
                        ?: ProviderPreset.CUSTOM
                    val protocol = ProviderProtocol.entries.firstOrNull { it.name == item.protocol }
                        ?: preset.protocol
                    val models = item.models.mapNotNull { model ->
                        if (model.id.isBlank()) null else ProviderModel(id = model.id, enabled = model.enabled)
                    }
                    val apiKey = keys[id].orEmpty()
                    add(
                        ProviderConnection(
                            id = id,
                            name = item.name,
                            preset = preset,
                            protocol = protocol,
                            baseUrl = item.baseUrl,
                            apiKey = apiKey,
                            models = models,
                            keyUnavailable = item.hasKey && apiKey.isBlank(),
                        ),
                    )
                }
            }
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun decodeKeys(encoded: String?): Map<String, String> {
        if (encoded.isNullOrBlank()) return emptyMap()
        val plaintext = CredentialCipher.decrypt(encoded, KEYS_ALIAS) ?: return emptyMap()
        return try {
            val element = json.parseToJsonElement(plaintext)
            val obj = element as? JsonObject ?: return emptyMap()
            buildMap {
                obj.forEach { (name, value) ->
                    val primitive = value as? JsonPrimitive
                    put(name, primitive?.content.orEmpty())
                }
            }
        } catch (_: SerializationException) {
            emptyMap()
        } catch (_: IllegalArgumentException) {
            emptyMap()
        }
    }

    private fun encodeSelection(selection: AgentModelChoice): String =
        json.encodeToString(
            StoredSelectionDto(
                connectionId = selection.connectionId,
                modelId = selection.modelId,
                effort = selection.effort.name,
            ),
        )

    private fun decodeSelection(raw: String?): AgentModelChoice? {
        if (raw.isNullOrBlank()) return null
        return try {
            val dto = json.decodeFromString<StoredSelectionDto>(raw)
            if (dto.connectionId.isBlank() || dto.modelId.isBlank()) return null
            val effort = ThinkingEffort.entries.firstOrNull { it.name == dto.effort }
                ?: ThinkingEffort.OFF
            AgentModelChoice(connectionId = dto.connectionId, modelId = dto.modelId, effort = effort)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Serializable
    private data class StoredModelDto(
        val id: String = "",
        val enabled: Boolean = false,
    )

    @Serializable
    private data class StoredConnectionDto(
        val id: String = "",
        val name: String = "",
        val preset: String = "",
        val protocol: String = "",
        val baseUrl: String = "",
        val hasKey: Boolean = false,
        val models: List<StoredModelDto> = emptyList(),
    )

    @Serializable
    private data class StoredSelectionDto(
        val connectionId: String = "",
        val modelId: String = "",
        val effort: String = "",
    )

    private companion object {
        const val STORE_NAME = "looma_agent"
        const val KEYS_ALIAS = "looma_provider_keys_v1"
        const val LEGACY_KEY_ALIAS = "looma_agent_api_key_v1"

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        val KEY_CONNECTIONS_JSON = stringPreferencesKey("provider_connections_json")
        val KEY_KEYS_ENCRYPTED = stringPreferencesKey("provider_keys_encrypted")
        val KEY_SELECTION_JSON = stringPreferencesKey("selected_model_json")
        val KEY_DISABLED_SKILLS = stringSetPreferencesKey("disabled_skills")

        val LEGACY_BASE_URL = stringPreferencesKey("base_url")
        val LEGACY_MODEL = stringPreferencesKey("model")
        val LEGACY_API_KEY = stringPreferencesKey("api_key_encrypted")
    }
}

package com.example.looma.feature.agent.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.looma.core.security.CredentialCipher
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.agentDataStore: DataStore<Preferences> by preferencesDataStore(name = "looma_agent")

data class AgentSettings(
    val baseUrl: String = "",
    val model: String = "",
    val apiKey: String? = null,
    val hasEncryptedKey: Boolean = false,
    val isLoaded: Boolean = false,
) {
    val keyUnavailable: Boolean get() = hasEncryptedKey && apiKey == null
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank() && apiKey != null

    override fun toString(): String =
        "AgentSettings(baseUrl=$baseUrl, model=$model, hasApiKey=${apiKey != null}, " +
            "hasEncryptedKey=$hasEncryptedKey, isLoaded=$isLoaded)"
}

class AgentPreferences(context: Context) {
    private val dataStore = context.applicationContext.agentDataStore

    val settings: Flow<AgentSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences ->
            val encryptedKey = preferences[KEY_API_KEY]?.takeIf { it.isNotBlank() }
            AgentSettings(
                baseUrl = preferences[KEY_BASE_URL].orEmpty(),
                model = preferences[KEY_MODEL].orEmpty(),
                apiKey = encryptedKey?.let { CredentialCipher.decrypt(it, KEY_ALIAS) },
                hasEncryptedKey = encryptedKey != null,
                isLoaded = true,
            )
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun current(): AgentSettings = settings.first()

    suspend fun save(baseUrl: String, model: String, apiKey: String) = withContext(Dispatchers.IO) {
        val encryptedKey = CredentialCipher.encrypt(apiKey.trim(), KEY_ALIAS)
        dataStore.edit { preferences ->
            preferences[KEY_BASE_URL] = baseUrl
            preferences[KEY_MODEL] = model
            preferences[KEY_API_KEY] = encryptedKey
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        dataStore.edit { preferences ->
            preferences.remove(KEY_BASE_URL)
            preferences.remove(KEY_MODEL)
            preferences.remove(KEY_API_KEY)
        }
    }

    private companion object {
        const val KEY_ALIAS = "looma_agent_api_key_v1"

        val KEY_BASE_URL = stringPreferencesKey("base_url")
        val KEY_MODEL = stringPreferencesKey("model")
        val KEY_API_KEY = stringPreferencesKey("api_key_encrypted")
    }
}

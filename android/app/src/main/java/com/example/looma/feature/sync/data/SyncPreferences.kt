package com.example.looma.feature.sync.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.looma.core.security.CredentialCipher
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
import com.example.looma.feature.sync.domain.S3SyncConfig
import com.example.looma.feature.sync.domain.SyncSettings
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class SyncPreferences(appPaths: AppPaths) {
    constructor(context: Context) : this(AppPaths(context))

    private val dataStore: DataStore<Preferences> = LoomaPreferencesDataStore.getOrCreate(appPaths, STORE_NAME)

    val settings: Flow<SyncSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val encrypted = prefs[KEY_CREDENTIALS_V1]
            val credentials = encrypted?.let(::decryptCredentials)
            SyncSettings(
                config = S3SyncConfig(
                    endpoint = prefs[KEY_ENDPOINT].orEmpty(),
                    region = prefs[KEY_REGION]?.takeIf { it.isNotBlank() } ?: S3SyncConfig.DEFAULT_REGION,
                    bucket = prefs[KEY_BUCKET].orEmpty(),
                    accessKey = credentials?.accessKey.orEmpty(),
                    secretKey = credentials?.secretKey.orEmpty(),
                    remotePrefix = prefs[KEY_REMOTE_PREFIX].orEmpty(),
                    pathStyle = prefs[KEY_PATH_STYLE] ?: false,
                ),
                credentialsUnavailable = encrypted != null && credentials == null,
            )
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun saveConfig(config: S3SyncConfig): Unit = withContext(Dispatchers.IO) {
        dataStore.edit { prefs ->
            prefs[KEY_ENDPOINT] = config.endpoint
            prefs[KEY_REGION] = config.region
            prefs[KEY_BUCKET] = config.bucket
            if (config.accessKey.isBlank() && config.secretKey.isBlank()) {
                prefs.remove(KEY_CREDENTIALS_V1)
            } else {
                prefs[KEY_CREDENTIALS_V1] = encryptCredentials(config.accessKey, config.secretKey)
            }
            prefs[KEY_REMOTE_PREFIX] = config.remotePrefix
            prefs[KEY_PATH_STYLE] = config.pathStyle
        }
    }

    private fun encryptCredentials(accessKey: String, secretKey: String): String =
        CredentialCipher.encrypt(
            plaintext = Json.encodeToString(SyncCredentialsPayload(accessKey, secretKey)),
            keyAlias = KEY_ALIAS,
        )

    private fun decryptCredentials(encoded: String): SyncCredentialsPayload? {
        val plaintext = CredentialCipher.decrypt(encoded, KEY_ALIAS) ?: return null
        return try {
            Json.decodeFromString<SyncCredentialsPayload>(plaintext)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Serializable
    private data class SyncCredentialsPayload(
        val accessKey: String,
        val secretKey: String,
    )

    private companion object {
        const val STORE_NAME = "vault_sync"
        const val KEY_ALIAS = "looma_sync_credentials_v1"

        val KEY_ENDPOINT = stringPreferencesKey("key_sync_endpoint")
        val KEY_REGION = stringPreferencesKey("key_sync_region")
        val KEY_BUCKET = stringPreferencesKey("key_sync_bucket")
        val KEY_CREDENTIALS_V1 = stringPreferencesKey("key_sync_credentials_v1")
        val KEY_REMOTE_PREFIX = stringPreferencesKey("key_sync_remote_prefix")
        val KEY_PATH_STYLE = booleanPreferencesKey("key_sync_path_style")
    }
}

package com.example.looma.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "looma_settings_preferences")

data class SettingsPreferencesData(
    val dynamicColor: Boolean?,
    val themePreset: String?,
    val keepEmptyNotes: Boolean?,
    val showInlineTitle: Boolean?,
    val toolbarOrderString: String?,
    val imageUploadTarget: String?,
    val s3Endpoint: String?,
    val s3Region: String?,
    val s3Bucket: String?,
    val s3AccessKey: String?,
    val s3SecretKey: String?,
    val s3PathPrefix: String?,
    val s3PublicBaseUrl: String?,
    val s3PathStyle: Boolean?,
    val s3PublicRead: Boolean?,
    val s3NamingTemplate: String? = null,
    val s3LinkFormat: String? = null,
    val s3CustomLinkTemplate: String? = null,
    val s3UrlSuffix: String? = null,
    val s3EncodeUrl: Boolean? = null,
    val s3OverwriteExisting: Boolean? = null,
    val s3CompressEnabled: Boolean? = null,
    val s3CompressQuality: Int? = null,
    val s3ConvertToWebp: Boolean? = null,
    val embeddingBackend: String?,
    val s3CredentialsUnavailable: Boolean = false,
    val syncEndpoint: String? = null,
    val syncRegion: String? = null,
    val syncBucket: String? = null,
    val syncAccessKey: String? = null,
    val syncSecretKey: String? = null,
    val syncRemotePrefix: String? = null,
    val syncPathStyle: Boolean? = null,
    val syncCredentialsUnavailable: Boolean = false,
    val askModelId: String? = null,
    val askEffort: String? = null,
    val askStrategy: String? = null,
)

class SettingsPreferences internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(context.applicationContext.settingsDataStore)

    val settingsDataFlow: Flow<SettingsPreferencesData> =
        dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { snapshot ->
                val preferences = migrateS3Credentials(snapshot)
                val encryptedCredentials = preferences[KEY_S3_CREDENTIALS_V1]
                val credentials = encryptedCredentials?.let { S3CredentialCipher.decrypt(it) }
                val encryptedSyncCredentials = preferences[KEY_SYNC_S3_CREDENTIALS_V1]
                val syncCredentials = encryptedSyncCredentials?.let {
                    S3CredentialCipher.decrypt(it, S3CredentialCipher.SYNC_KEY_ALIAS)
                }
                SettingsPreferencesData(
                    dynamicColor = preferences[KEY_DYNAMIC_COLOR],
                    themePreset = preferences[KEY_THEME_PRESET],
                    keepEmptyNotes = preferences[KEY_KEEP_EMPTY_NOTES],
                    showInlineTitle = preferences[KEY_SHOW_INLINE_TITLE],
                    toolbarOrderString = preferences[KEY_TOOLBAR_ORDER],
                    imageUploadTarget = preferences[KEY_IMAGE_UPLOAD_TARGET],
                    s3Endpoint = preferences[KEY_S3_ENDPOINT],
                    s3Region = preferences[KEY_S3_REGION],
                    s3Bucket = preferences[KEY_S3_BUCKET],
                    s3AccessKey = if (encryptedCredentials == null) preferences[KEY_S3_ACCESS_KEY] else credentials?.first,
                    s3SecretKey = if (encryptedCredentials == null) preferences[KEY_S3_SECRET_KEY] else credentials?.second,
                    s3PathPrefix = preferences[KEY_S3_PATH_PREFIX],
                    s3PublicBaseUrl = preferences[KEY_S3_PUBLIC_BASE_URL],
                    s3PathStyle = preferences[KEY_S3_PATH_STYLE],
                    s3PublicRead = preferences[KEY_S3_PUBLIC_READ],
                    s3NamingTemplate = preferences[KEY_S3_NAMING_TEMPLATE],
                    s3LinkFormat = preferences[KEY_S3_LINK_FORMAT],
                    s3CustomLinkTemplate = preferences[KEY_S3_CUSTOM_LINK_TEMPLATE],
                    s3UrlSuffix = preferences[KEY_S3_URL_SUFFIX],
                    s3EncodeUrl = preferences[KEY_S3_ENCODE_URL],
                    s3OverwriteExisting = preferences[KEY_S3_OVERWRITE_EXISTING],
                    s3CompressEnabled = preferences[KEY_S3_COMPRESS_ENABLED],
                    s3CompressQuality = preferences[KEY_S3_COMPRESS_QUALITY],
                    s3ConvertToWebp = preferences[KEY_S3_CONVERT_TO_WEBP],
                    embeddingBackend = preferences[KEY_EMBEDDING_BACKEND],
                    s3CredentialsUnavailable = encryptedCredentials != null && credentials == null,
                    syncEndpoint = preferences[KEY_SYNC_S3_ENDPOINT],
                    syncRegion = preferences[KEY_SYNC_S3_REGION],
                    syncBucket = preferences[KEY_SYNC_S3_BUCKET],
                    syncAccessKey = syncCredentials?.first,
                    syncSecretKey = syncCredentials?.second,
                    syncRemotePrefix = preferences[KEY_SYNC_S3_REMOTE_PREFIX],
                    syncPathStyle = preferences[KEY_SYNC_S3_PATH_STYLE],
                    syncCredentialsUnavailable = encryptedSyncCredentials != null && syncCredentials == null,
                    askModelId = preferences[KEY_ASK_MODEL],
                    askEffort = preferences[KEY_ASK_EFFORT],
                    askStrategy = preferences[KEY_ASK_STRATEGY],
                )
            }
            .flowOn(Dispatchers.IO)

    private suspend fun migrateS3Credentials(snapshot: Preferences): Preferences {
        if (snapshot[KEY_S3_ACCESS_KEY] == null && snapshot[KEY_S3_SECRET_KEY] == null) return snapshot

        return try {
            dataStore.edit { preferences ->
                val accessKey = preferences[KEY_S3_ACCESS_KEY]
                val secretKey = preferences[KEY_S3_SECRET_KEY]
                if (accessKey != null || secretKey != null) {
                    val encryptedCredentials = preferences[KEY_S3_CREDENTIALS_V1]
                    if (encryptedCredentials == null) {
                        preferences.replaceS3Credentials(accessKey.orEmpty(), secretKey.orEmpty(), replaceInvalidKey = false)
                    } else if (S3CredentialCipher.decrypt(encryptedCredentials) != null) {
                        preferences.remove(KEY_S3_ACCESS_KEY)
                        preferences.remove(KEY_S3_SECRET_KEY)
                    }
                }
            }
        } catch (_: IOException) {
            snapshot
        }
    }

    private fun MutablePreferences.replaceEncryptedCredentials(
        key: Preferences.Key<String>,
        keyAlias: String,
        accessKey: String,
        secretKey: String,
        replaceInvalidKey: Boolean,
    ) {
        if (accessKey.isEmpty() && secretKey.isEmpty()) {
            remove(key)
        } else {
            this[key] = S3CredentialCipher.encrypt(accessKey, secretKey, replaceInvalidKey, keyAlias)
        }
    }

    private fun MutablePreferences.replaceS3Credentials(
        accessKey: String,
        secretKey: String,
        replaceInvalidKey: Boolean,
    ) {
        replaceEncryptedCredentials(
            key = KEY_S3_CREDENTIALS_V1,
            keyAlias = S3CredentialCipher.DEFAULT_KEY_ALIAS,
            accessKey = accessKey,
            secretKey = secretKey,
            replaceInvalidKey = replaceInvalidKey,
        )
        remove(KEY_S3_ACCESS_KEY)
        remove(KEY_S3_SECRET_KEY)
    }

    suspend fun saveToolbarOrder(orderString: String) {
        dataStore.edit { it[KEY_TOOLBAR_ORDER] = orderString }
    }
    suspend fun saveDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }
    suspend fun saveThemePreset(presetName: String) {
        dataStore.edit { it[KEY_THEME_PRESET] = presetName }
    }
    suspend fun saveKeepEmptyNotes(keep: Boolean) {
        dataStore.edit { it[KEY_KEEP_EMPTY_NOTES] = keep }
    }

    suspend fun saveShowInlineTitle(show: Boolean) {
        dataStore.edit { it[KEY_SHOW_INLINE_TITLE] = show }
    }

    suspend fun saveImageUploadTarget(target: String) {
        dataStore.edit { it[KEY_IMAGE_UPLOAD_TARGET] = target }
    }

    suspend fun saveS3ImageBed(config: S3ImageBedConfig): Unit = withContext(Dispatchers.IO) {
        dataStore.edit {
            it[KEY_S3_ENDPOINT] = config.endpoint
            it[KEY_S3_REGION] = config.region
            it[KEY_S3_BUCKET] = config.bucket
            it.replaceS3Credentials(config.accessKey, config.secretKey, replaceInvalidKey = true)
            it[KEY_S3_PATH_PREFIX] = config.pathPrefix
            it[KEY_S3_PUBLIC_BASE_URL] = config.publicBaseUrl
            it[KEY_S3_PATH_STYLE] = config.pathStyle
            it[KEY_S3_PUBLIC_READ] = config.publicRead
            it[KEY_S3_NAMING_TEMPLATE] = config.namingTemplate
            it[KEY_S3_LINK_FORMAT] = config.linkFormat.name
            it[KEY_S3_CUSTOM_LINK_TEMPLATE] = config.customLinkTemplate
            it[KEY_S3_URL_SUFFIX] = config.urlSuffix
            it[KEY_S3_ENCODE_URL] = config.encodeUrl
            it[KEY_S3_OVERWRITE_EXISTING] = config.overwriteExisting
            it[KEY_S3_COMPRESS_ENABLED] = config.compressEnabled
            it[KEY_S3_COMPRESS_QUALITY] = config.compressQuality
            it[KEY_S3_CONVERT_TO_WEBP] = config.convertToWebp
        }
    }

    suspend fun updateS3ImageBedOptions(transform: (S3ImageBedConfig) -> S3ImageBedConfig): Unit =
        withContext(Dispatchers.IO) {
            dataStore.edit { prefs ->
                val current = S3ImageBedConfig(
                    namingTemplate = prefs[KEY_S3_NAMING_TEMPLATE]?.takeIf { it.isNotBlank() }
                        ?: S3ImageBedConfig.DEFAULT_NAMING_TEMPLATE,
                    linkFormat = prefs[KEY_S3_LINK_FORMAT]
                        ?.let { stored -> ImageLinkFormat.entries.firstOrNull { it.name == stored } }
                        ?: ImageLinkFormat.Markdown,
                    customLinkTemplate = prefs[KEY_S3_CUSTOM_LINK_TEMPLATE]
                        ?: S3ImageBedConfig.DEFAULT_CUSTOM_LINK_TEMPLATE,
                    urlSuffix = prefs[KEY_S3_URL_SUFFIX].orEmpty(),
                    encodeUrl = prefs[KEY_S3_ENCODE_URL] ?: true,
                    overwriteExisting = prefs[KEY_S3_OVERWRITE_EXISTING] ?: true,
                    compressEnabled = prefs[KEY_S3_COMPRESS_ENABLED] ?: false,
                    compressQuality = (prefs[KEY_S3_COMPRESS_QUALITY]
                        ?: S3ImageBedConfig.DEFAULT_COMPRESS_QUALITY).coerceIn(10, 100),
                    convertToWebp = prefs[KEY_S3_CONVERT_TO_WEBP] ?: false,
                )
                val updated = transform(current)
                prefs[KEY_S3_NAMING_TEMPLATE] = updated.namingTemplate
                prefs[KEY_S3_LINK_FORMAT] = updated.linkFormat.name
                prefs[KEY_S3_CUSTOM_LINK_TEMPLATE] = updated.customLinkTemplate
                prefs[KEY_S3_URL_SUFFIX] = updated.urlSuffix
                prefs[KEY_S3_ENCODE_URL] = updated.encodeUrl
                prefs[KEY_S3_OVERWRITE_EXISTING] = updated.overwriteExisting
                prefs[KEY_S3_COMPRESS_ENABLED] = updated.compressEnabled
                prefs[KEY_S3_COMPRESS_QUALITY] = updated.compressQuality
                prefs[KEY_S3_CONVERT_TO_WEBP] = updated.convertToWebp
            }
        }

    suspend fun saveSyncConfig(config: S3SyncConfig): Unit = withContext(Dispatchers.IO) {
        dataStore.edit {
            it[KEY_SYNC_S3_ENDPOINT] = config.endpoint
            it[KEY_SYNC_S3_REGION] = config.region
            it[KEY_SYNC_S3_BUCKET] = config.bucket
            it.replaceEncryptedCredentials(
                key = KEY_SYNC_S3_CREDENTIALS_V1,
                keyAlias = S3CredentialCipher.SYNC_KEY_ALIAS,
                accessKey = config.accessKey,
                secretKey = config.secretKey,
                replaceInvalidKey = true,
            )
            it[KEY_SYNC_S3_REMOTE_PREFIX] = config.remotePrefix
            it[KEY_SYNC_S3_PATH_STYLE] = config.pathStyle
        }
    }

    suspend fun saveEmbeddingBackend(backend: String) {
        dataStore.edit { it[KEY_EMBEDDING_BACKEND] = backend }
    }

    suspend fun saveAskModel(modelId: String, effort: String, strategy: String?) {
        dataStore.edit {
            it[KEY_ASK_MODEL] = modelId
            it[KEY_ASK_EFFORT] = effort
            if (strategy == null) it.remove(KEY_ASK_STRATEGY) else it[KEY_ASK_STRATEGY] = strategy
        }
    }

    companion object {
        val KEY_DYNAMIC_COLOR = booleanPreferencesKey("key_dynamic_color")
        val KEY_THEME_PRESET = stringPreferencesKey("key_theme_preset")
        val KEY_KEEP_EMPTY_NOTES = booleanPreferencesKey("key_keep_empty_notes")
        val KEY_SHOW_INLINE_TITLE = booleanPreferencesKey("key_show_inline_title")
        val KEY_TOOLBAR_ORDER = stringPreferencesKey("key_toolbar_order")
        val KEY_IMAGE_UPLOAD_TARGET = stringPreferencesKey("key_image_upload_target")
        val KEY_S3_ENDPOINT = stringPreferencesKey("key_s3_endpoint")
        val KEY_S3_REGION = stringPreferencesKey("key_s3_region")
        val KEY_S3_BUCKET = stringPreferencesKey("key_s3_bucket")
        val KEY_S3_ACCESS_KEY = stringPreferencesKey("key_s3_access_key")
        val KEY_S3_SECRET_KEY = stringPreferencesKey("key_s3_secret_key")
        internal val KEY_S3_CREDENTIALS_V1 = stringPreferencesKey("key_s3_credentials_v1")
        val KEY_S3_PATH_PREFIX = stringPreferencesKey("key_s3_path_prefix")
        val KEY_S3_PUBLIC_BASE_URL = stringPreferencesKey("key_s3_public_base_url")
        val KEY_S3_PATH_STYLE = booleanPreferencesKey("key_s3_path_style")
        val KEY_S3_PUBLIC_READ = booleanPreferencesKey("key_s3_public_read")
        val KEY_S3_NAMING_TEMPLATE = stringPreferencesKey("key_s3_naming_template")
        val KEY_S3_LINK_FORMAT = stringPreferencesKey("key_s3_link_format")
        val KEY_S3_CUSTOM_LINK_TEMPLATE = stringPreferencesKey("key_s3_custom_link_template")
        val KEY_S3_URL_SUFFIX = stringPreferencesKey("key_s3_url_suffix")
        val KEY_S3_ENCODE_URL = booleanPreferencesKey("key_s3_encode_url")
        val KEY_S3_OVERWRITE_EXISTING = booleanPreferencesKey("key_s3_overwrite_existing")
        val KEY_S3_COMPRESS_ENABLED = booleanPreferencesKey("key_s3_compress_enabled")
        val KEY_S3_COMPRESS_QUALITY = intPreferencesKey("key_s3_compress_quality")
        val KEY_S3_CONVERT_TO_WEBP = booleanPreferencesKey("key_s3_convert_to_webp")
        val KEY_SYNC_S3_ENDPOINT = stringPreferencesKey("key_sync_s3_endpoint")
        val KEY_SYNC_S3_REGION = stringPreferencesKey("key_sync_s3_region")
        val KEY_SYNC_S3_BUCKET = stringPreferencesKey("key_sync_s3_bucket")
        private val KEY_SYNC_S3_CREDENTIALS_V1 = stringPreferencesKey("key_sync_s3_credentials_v1")
        val KEY_SYNC_S3_REMOTE_PREFIX = stringPreferencesKey("key_sync_s3_remote_prefix")
        val KEY_SYNC_S3_PATH_STYLE = booleanPreferencesKey("key_sync_s3_path_style")
        val KEY_EMBEDDING_BACKEND = stringPreferencesKey("key_embedding_backend")
        val KEY_ASK_MODEL = stringPreferencesKey("key_ask_model")
        val KEY_ASK_EFFORT = stringPreferencesKey("key_ask_effort")
        val KEY_ASK_STRATEGY = stringPreferencesKey("key_ask_strategy")
    }
}

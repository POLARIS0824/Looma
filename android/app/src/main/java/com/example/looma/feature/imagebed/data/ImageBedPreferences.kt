package com.example.looma.feature.imagebed.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.looma.core.security.CredentialCipher
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
import com.example.looma.feature.imagebed.domain.ImageBedSettings
import com.example.looma.feature.imagebed.domain.ImageLinkFormat
import com.example.looma.feature.imagebed.domain.ImageUploadTarget
import com.example.looma.feature.imagebed.domain.S3ConnectionConfig
import com.example.looma.feature.imagebed.domain.S3ImageBedConfig
import com.example.looma.feature.imagebed.domain.S3UploadOptions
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

class ImageBedPreferences(appPaths: AppPaths) {
    constructor(context: Context) : this(AppPaths(context))

    private val dataStore: DataStore<Preferences> = LoomaPreferencesDataStore.getOrCreate(appPaths, STORE_NAME)

    val settings: Flow<ImageBedSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val encryptedCredentials = preferences[KEY_S3_CREDENTIALS_V1]
            val credentials = encryptedCredentials?.let(::decryptCredentials)
            ImageBedSettings(
                target = preferences[KEY_IMAGE_UPLOAD_TARGET]
                    ?.let { stored -> ImageUploadTarget.entries.firstOrNull { it.name == stored } }
                    ?: ImageUploadTarget.LocalAttachment,
                s3 = S3ImageBedConfig(
                    connection = readS3Connection(preferences, credentials),
                    options = readS3Options(preferences),
                ),
                s3CredentialsUnavailable = encryptedCredentials != null && credentials == null,
            )
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun saveTarget(target: ImageUploadTarget) {
        dataStore.edit { prefs ->
            prefs[KEY_IMAGE_UPLOAD_TARGET] = target.name
        }
    }

    suspend fun saveS3Connection(connection: S3ConnectionConfig): Unit = withContext(Dispatchers.IO) {
        dataStore.edit { prefs ->
            prefs[KEY_S3_ENDPOINT] = connection.endpoint
            prefs[KEY_S3_REGION] = connection.region
            prefs[KEY_S3_BUCKET] = connection.bucket
            if (connection.accessKey.isBlank() && connection.secretKey.isBlank()) {
                prefs.remove(KEY_S3_CREDENTIALS_V1)
            } else {
                prefs[KEY_S3_CREDENTIALS_V1] = encryptCredentials(connection.accessKey, connection.secretKey)
            }
            prefs[KEY_S3_PATH_PREFIX] = connection.pathPrefix
            prefs[KEY_S3_PUBLIC_BASE_URL] = connection.publicBaseUrl
            prefs[KEY_S3_PATH_STYLE] = connection.pathStyle
            prefs[KEY_S3_PUBLIC_READ] = connection.publicRead
        }
    }

    suspend fun updateS3Options(transform: (S3UploadOptions) -> S3UploadOptions): Unit =
        withContext(Dispatchers.IO) {
            dataStore.edit { prefs ->
                val updated = transform(readS3Options(prefs))
                prefs[KEY_S3_NAMING_TEMPLATE] = updated.namingTemplate
                prefs[KEY_S3_LINK_FORMAT] = updated.linkFormat.name
                prefs[KEY_S3_CUSTOM_LINK_TEMPLATE] = updated.customLinkTemplate
                prefs[KEY_S3_URL_SUFFIX] = updated.urlSuffix
                prefs[KEY_S3_ENCODE_URL] = updated.encodeUrl
                prefs[KEY_S3_OVERWRITE_EXISTING] = updated.overwriteExisting
                prefs[KEY_S3_COMPRESS_ENABLED] = updated.compressEnabled
                prefs[KEY_S3_COMPRESS_QUALITY] = updated.compressQuality.coerceIn(S3UploadOptions.COMPRESS_QUALITY_RANGE)
                prefs[KEY_S3_CONVERT_TO_WEBP] = updated.convertToWebp
            }
        }

    private fun readS3Connection(
        prefs: Preferences,
        credentials: S3CredentialsPayload?,
    ): S3ConnectionConfig = S3ConnectionConfig(
        endpoint = prefs[KEY_S3_ENDPOINT].orEmpty(),
        region = prefs[KEY_S3_REGION]?.takeIf { it.isNotBlank() } ?: S3ConnectionConfig.DEFAULT_REGION,
        bucket = prefs[KEY_S3_BUCKET].orEmpty(),
        accessKey = credentials?.accessKey.orEmpty(),
        secretKey = credentials?.secretKey.orEmpty(),
        pathPrefix = prefs[KEY_S3_PATH_PREFIX].orEmpty(),
        publicBaseUrl = prefs[KEY_S3_PUBLIC_BASE_URL].orEmpty(),
        pathStyle = prefs[KEY_S3_PATH_STYLE] ?: true,
        publicRead = prefs[KEY_S3_PUBLIC_READ] ?: false,
    )

    private fun readS3Options(prefs: Preferences): S3UploadOptions = S3UploadOptions(
        namingTemplate = prefs[KEY_S3_NAMING_TEMPLATE]?.takeIf { it.isNotBlank() }
            ?: S3UploadOptions.DEFAULT_NAMING_TEMPLATE,
        linkFormat = prefs[KEY_S3_LINK_FORMAT]
            ?.let { stored -> ImageLinkFormat.entries.firstOrNull { it.name == stored } }
            ?: ImageLinkFormat.Markdown,
        customLinkTemplate = prefs[KEY_S3_CUSTOM_LINK_TEMPLATE]
            ?: S3UploadOptions.DEFAULT_CUSTOM_LINK_TEMPLATE,
        urlSuffix = prefs[KEY_S3_URL_SUFFIX].orEmpty(),
        encodeUrl = prefs[KEY_S3_ENCODE_URL] ?: true,
        overwriteExisting = prefs[KEY_S3_OVERWRITE_EXISTING] ?: true,
        compressEnabled = prefs[KEY_S3_COMPRESS_ENABLED] ?: false,
        compressQuality = (prefs[KEY_S3_COMPRESS_QUALITY]
            ?: S3UploadOptions.DEFAULT_COMPRESS_QUALITY).coerceIn(S3UploadOptions.COMPRESS_QUALITY_RANGE),
        convertToWebp = prefs[KEY_S3_CONVERT_TO_WEBP] ?: false,
    )

    private fun encryptCredentials(accessKey: String, secretKey: String): String =
        CredentialCipher.encrypt(
            plaintext = Json.encodeToString(S3CredentialsPayload(accessKey, secretKey)),
            keyAlias = KEY_ALIAS,
        )

    private fun decryptCredentials(encoded: String): S3CredentialsPayload? {
        val plaintext = CredentialCipher.decrypt(encoded, KEY_ALIAS) ?: return null
        return try {
            Json.decodeFromString<S3CredentialsPayload>(plaintext)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Serializable
    private data class S3CredentialsPayload(
        val accessKey: String,
        val secretKey: String,
    )

    private companion object {
        const val STORE_NAME = "image_bed"
        const val KEY_ALIAS = "looma_s3_credentials_v1"

        val KEY_IMAGE_UPLOAD_TARGET = stringPreferencesKey("key_image_upload_target")
        val KEY_S3_ENDPOINT = stringPreferencesKey("key_s3_endpoint")
        val KEY_S3_REGION = stringPreferencesKey("key_s3_region")
        val KEY_S3_BUCKET = stringPreferencesKey("key_s3_bucket")
        val KEY_S3_CREDENTIALS_V1 = stringPreferencesKey("key_s3_credentials_v1")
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
    }
}

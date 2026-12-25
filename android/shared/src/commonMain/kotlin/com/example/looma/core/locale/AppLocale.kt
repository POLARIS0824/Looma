package com.example.looma.core.locale

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class AppLanguage(val tag: String?) {
    System(null),
    English("en"),
    Chinese("zh"),
    ;

    companion object {
        fun fromTag(tag: String?): AppLanguage = when {
            tag.isNullOrBlank() -> System
            tag.startsWith("zh", ignoreCase = true) -> Chinese
            tag.startsWith("en", ignoreCase = true) -> English
            else -> System
        }

        fun fromPreference(raw: String?): AppLanguage? = when (raw) {
            null -> null
            SYSTEM_VALUE -> System
            else -> fromTag(raw)
        }

        private const val SYSTEM_VALUE = "system"

        fun toPreference(language: AppLanguage): String = language.tag ?: SYSTEM_VALUE
    }
}

val LocalAppLanguage = compositionLocalOf { AppLanguage.System }

expect fun currentPlatformLocale(): AppLanguage

expect fun applyPlatformLocale(language: AppLanguage)

@Composable
expect fun ProvideAppLocale(
    language: AppLanguage,
    content: @Composable () -> Unit,
)

class AppLocalePreferences(
    private val dataStore: DataStore<Preferences>,
) {
    val storedLanguage: Flow<AppLanguage?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> AppLanguage.fromPreference(prefs[APP_LANGUAGE]) }
        .distinctUntilChanged()

    val language: Flow<AppLanguage> = storedLanguage
        .map { stored -> stored ?: currentPlatformLocale() }
        .distinctUntilChanged()

    suspend fun setLanguage(language: AppLanguage) {
        dataStore.edit { prefs ->
            prefs[APP_LANGUAGE] = AppLanguage.toPreference(language)
        }
        applyPlatformLocale(language)
    }

    private companion object {
        val APP_LANGUAGE = stringPreferencesKey("app_language")
    }
}

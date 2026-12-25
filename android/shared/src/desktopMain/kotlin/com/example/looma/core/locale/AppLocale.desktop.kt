package com.example.looma.core.locale

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File
import java.util.Locale

private val initialSystemLocale: Locale = Locale.getDefault()

@Volatile
private var activeDesktopLanguage: AppLanguage = AppLanguage.System

actual fun currentPlatformLocale(): AppLanguage = activeDesktopLanguage

actual fun applyPlatformLocale(language: AppLanguage) {
    activeDesktopLanguage = language
    val target = when (language) {
        AppLanguage.System -> initialSystemLocale
        AppLanguage.English -> Locale.ENGLISH
        AppLanguage.Chinese -> Locale.SIMPLIFIED_CHINESE
    }
    if (Locale.getDefault() != target) {
        Locale.setDefault(target)
    }
}

@Composable
actual fun ProvideAppLocale(
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    applyPlatformLocale(language)
    CompositionLocalProvider(LocalAppLanguage provides language) {
        key(language) {
            content()
        }
    }
}

fun createDesktopLocaleDataStore(file: File): DataStore<Preferences> {
    file.parentFile?.mkdirs()
    return PreferenceDataStoreFactory.create(produceFile = { file })
}

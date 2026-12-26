package com.example.looma.core.locale

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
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
    CompositionLocalProvider(
        LocalAppLanguage provides language,
        content = content,
    )
}

fun createDesktopLocaleDataStore(file: File): DataStore<Preferences> {
    file.parentFile?.mkdirs()
    return PreferenceDataStoreFactory.create(produceFile = { file })
}

fun openDesktopLocaleDataStore(
    appPaths: AppPaths,
    legacyFile: File = defaultLegacyDesktopLocaleFile(),
): DataStore<Preferences> {
    val targetFile = File(appPaths.dataStorePath(DESKTOP_LOCALE_STORE_NAME))
    if (!targetFile.exists() && legacyFile.isFile) {
        runCatching {
            targetFile.parentFile?.mkdirs()
            legacyFile.copyTo(targetFile, overwrite = false)
        }
    }
    return LoomaPreferencesDataStore.getOrCreate(appPaths, DESKTOP_LOCALE_STORE_NAME)
}

fun defaultLegacyDesktopLocaleFile(
    userHome: String = System.getProperty("user.home").orEmpty(),
): File = File(File(userHome, ".looma"), "$DESKTOP_LOCALE_STORE_NAME.preferences_pb")

const val DESKTOP_LOCALE_STORE_NAME = "looma_locale"

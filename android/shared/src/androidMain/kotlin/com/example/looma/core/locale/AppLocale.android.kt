package com.example.looma.core.locale

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.os.LocaleListCompat

actual fun currentPlatformLocale(): AppLanguage {
    val language = AppCompatDelegate.getApplicationLocales()[0]?.language
    return AppLanguage.fromTag(language)
}

actual fun applyPlatformLocale(language: AppLanguage) {
    if (currentPlatformLocale() == language) return
    val tag = language.tag
    AppCompatDelegate.setApplicationLocales(
        if (tag == null) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(tag)
        },
    )
}

@Composable
actual fun ProvideAppLocale(
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAppLanguage provides language, content = content)
}

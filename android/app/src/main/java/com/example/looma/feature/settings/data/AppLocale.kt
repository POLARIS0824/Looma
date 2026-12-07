package com.example.looma.feature.settings.data

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

enum class AppLanguage(val tag: String?) {
    System(null),
    English("en"),
    Chinese("zh"),
}

object AppLocale {
    fun current(): AppLanguage {
        val language = AppCompatDelegate.getApplicationLocales()[0]?.language
        return when {
            language.isNullOrBlank() -> AppLanguage.System
            language == "zh" -> AppLanguage.Chinese
            language == "en" -> AppLanguage.English
            else -> AppLanguage.System
        }
    }

    fun apply(language: AppLanguage) {
        val tag = language.tag
        AppCompatDelegate.setApplicationLocales(
            if (tag == null) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(tag)
            },
        )
    }
}

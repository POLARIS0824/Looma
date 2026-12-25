package com.example.looma.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.AppLocalePreferences
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.settings.data.AppearancePreferences
import com.example.looma.feature.settings.data.AppearanceSettings
import com.example.looma.feature.settings.ui.SettingsViewModel
import kotlinx.coroutines.flow.Flow

class SettingsModule(
    context: Context,
    private val vaults: VaultRepository,
    val storage: VaultStorageAccess,
) {
    val preferences: AppearancePreferences = AppearancePreferences(context)
    val localePreferences: AppLocalePreferences = AppLocalePreferences(preferences.dataStore)
    val appearance: Flow<AppearanceSettings> = preferences.appearance
    val language: Flow<AppLanguage> = localePreferences.language

    fun settingsViewModelFactory(): ViewModelProvider.Factory =
        SettingsViewModel.factory(preferences, localePreferences, vaults, storage)
}

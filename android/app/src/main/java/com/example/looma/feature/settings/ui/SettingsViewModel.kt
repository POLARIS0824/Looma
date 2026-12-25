package com.example.looma.feature.settings.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.AppLocalePreferences
import com.example.looma.core.locale.currentPlatformLocale
import com.example.looma.core.ui.theme.ThemePreset
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStatus
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.settings.data.AppearancePreferences
import com.example.looma.feature.settings.data.AppearanceSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val appearance: AppearanceSettings = AppearanceSettings(
        dynamicColor = true,
        themePreset = ThemePreset.Default,
        isLoaded = false,
    ),
    val language: AppLanguage = AppLanguage.System,
    val vaultStatus: VaultStatus = VaultStatus.Checking,
    val hasStorageAccess: Boolean = false,
)

class SettingsViewModel(
    private val preferences: AppearancePreferences,
    private val localePreferences: AppLocalePreferences,
    private val vaults: VaultRepository,
    private val storage: VaultStorageAccess,
) : ViewModel() {

    private val storageAccess = MutableStateFlow(storage.hasAccess())

    val uiState: StateFlow<SettingsUiState> = combine(
        preferences.appearance,
        localePreferences.language,
        vaults.status,
        storageAccess,
    ) { appearance, language, vaultStatus, hasAccess ->
        SettingsUiState(
            appearance = appearance,
            language = language,
            vaultStatus = vaultStatus,
            hasStorageAccess = hasAccess,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            language = currentPlatformLocale(),
            vaultStatus = vaults.status.value,
            hasStorageAccess = storageAccess.value,
        ),
    )

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferences.setDynamicColor(enabled) }
    }

    fun setThemePreset(preset: ThemePreset) {
        viewModelScope.launch {
            preferences.setThemePreset(preset)
            preferences.setDynamicColor(false)
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { localePreferences.setLanguage(language) }
    }

    fun refreshStorageAccess() {
        storageAccess.value = storage.hasAccess()
        vaults.refresh()
    }

    companion object {
        fun factory(
            preferences: AppearancePreferences,
            localePreferences: AppLocalePreferences,
            vaults: VaultRepository,
            storage: VaultStorageAccess,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { SettingsViewModel(preferences, localePreferences, vaults, storage) }
        }
    }
}

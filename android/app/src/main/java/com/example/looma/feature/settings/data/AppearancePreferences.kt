package com.example.looma.feature.settings.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.looma.core.ui.theme.ThemePreset
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.appearanceDataStore: DataStore<Preferences> by preferencesDataStore(name = "looma_appearance")

data class AppearanceSettings(
    val dynamicColor: Boolean = true,
    val themePreset: ThemePreset = ThemePreset.Default,
    val isLoaded: Boolean = false,
)

class AppearancePreferences(context: Context) {
    internal val dataStore = context.applicationContext.appearanceDataStore

    val appearance: Flow<AppearanceSettings> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            AppearanceSettings(
                dynamicColor = p[DYNAMIC_COLOR] ?: true,
                themePreset = parseThemePreset(p[THEME_PRESET]),
                isLoaded = true,
            )
        }
        .distinctUntilChanged()

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[DYNAMIC_COLOR] = enabled }
    }

    suspend fun setThemePreset(preset: ThemePreset) {
        dataStore.edit { it[THEME_PRESET] = preset.name }
    }

    private fun parseThemePreset(raw: String?): ThemePreset =
        ThemePreset.entries.firstOrNull { it.name == raw } ?: ThemePreset.Default

    private companion object {
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
    }
}

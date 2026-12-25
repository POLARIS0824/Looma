package com.example.looma.core.locale

import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.settings_title
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLocaleDesktopTest {

    @Test
    fun tagAndPreferenceConversionsHandleSupportedLocales() {
        assertEquals(AppLanguage.System, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.System, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.English, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.English, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.Chinese, AppLanguage.fromTag("zh"))
        assertEquals(AppLanguage.Chinese, AppLanguage.fromTag("zh-Hans-CN"))
        assertEquals(AppLanguage.System, AppLanguage.fromTag("fr"))

        assertEquals(null, AppLanguage.fromPreference(null))
        assertEquals(AppLanguage.System, AppLanguage.fromPreference(AppLanguage.toPreference(AppLanguage.System)))
        assertEquals(AppLanguage.English, AppLanguage.fromPreference(AppLanguage.toPreference(AppLanguage.English)))
        assertEquals(AppLanguage.Chinese, AppLanguage.fromPreference(AppLanguage.toPreference(AppLanguage.Chinese)))
    }

    @Test
    fun preferencesPersistAndSwitchComposeResourcesImmediately() = runTest {
        val previousLocale = Locale.getDefault()
        val tempDir = Files.createTempDirectory("looma-locale-test").toFile()
        val storeFile = File(tempDir, "locale.preferences_pb")
        try {
            val prefs = AppLocalePreferences(createDesktopLocaleDataStore(storeFile))

            prefs.setLanguage(AppLanguage.Chinese)
            assertEquals(AppLanguage.Chinese, prefs.language.first())
            assertEquals(AppLanguage.Chinese, currentPlatformLocale())
            assertEquals("zh", Locale.getDefault().language)
            assertEquals("设置", getString(Res.string.settings_title))

            prefs.setLanguage(AppLanguage.English)
            assertEquals(AppLanguage.English, prefs.language.first())
            assertEquals(AppLanguage.English, currentPlatformLocale())
            assertEquals("en", Locale.getDefault().language)
            assertEquals("Settings", getString(Res.string.settings_title))

            val reloadedFile = File(tempDir, "locale-reloaded.preferences_pb")
            storeFile.copyTo(reloadedFile, overwrite = true)
            val reloaded = AppLocalePreferences(createDesktopLocaleDataStore(reloadedFile))
            assertEquals(AppLanguage.English, reloaded.storedLanguage.first())
            assertEquals(AppLanguage.English, reloaded.language.first())
        } finally {
            applyPlatformLocale(AppLanguage.System)
            Locale.setDefault(previousLocale)
            tempDir.deleteRecursively()
        }
    }
}

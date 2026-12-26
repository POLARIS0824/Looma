package com.example.looma.core.locale

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.looma.core.storage.AppPaths
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.settings_title
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppLocaleDesktopTest {

    @get:Rule
    val composeRule = createComposeRule()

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

    @Test
    fun provideAppLocaleSwitchesStringsWithoutResettingRememberedState() {
        val previousLocale = Locale.getDefault()
        try {
            var currentLanguage by mutableStateOf(AppLanguage.English)
            var capturedBackStackSize = 0
            var capturedSearchQuery = ""
            var capturedSelectionCount = 0
            var capturedEditorDraft = ""

            composeRule.setContent {
                ProvideAppLocale(language = currentLanguage) {
                    val backStack = remember { mutableStateListOf("notes", "detail/a.md") }
                    val searchQuery = remember { mutableStateOf("architecture") }
                    val selection = remember { mutableStateOf(setOf("a.md", "b.md")) }
                    val editorDraft = remember { mutableStateOf("unsaved markdown body") }

                    capturedBackStackSize = backStack.size
                    capturedSearchQuery = searchQuery.value
                    capturedSelectionCount = selection.value.size
                    capturedEditorDraft = editorDraft.value

                    Text(text = stringResource(Res.string.settings_title))
                }
            }

            composeRule.onNodeWithText("Settings").assertIsDisplayed()
            assertEquals(2, capturedBackStackSize)
            assertEquals("architecture", capturedSearchQuery)
            assertEquals(2, capturedSelectionCount)
            assertEquals("unsaved markdown body", capturedEditorDraft)

            composeRule.runOnUiThread {
                currentLanguage = AppLanguage.Chinese
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("设置").assertIsDisplayed()
            assertEquals(2, capturedBackStackSize)
            assertEquals("architecture", capturedSearchQuery)
            assertEquals(2, capturedSelectionCount)
            assertEquals("unsaved markdown body", capturedEditorDraft)
        } finally {
            applyPlatformLocale(AppLanguage.System)
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun openDesktopLocaleDataStoreMigratesLegacyFileOnce() = runTest {
        val previousLocale = Locale.getDefault()
        val tempDir = Files.createTempDirectory("looma-locale-migration").toFile()
        try {
            val legacyFile = File(File(tempDir, "legacy"), "looma_locale.preferences_pb")
            val legacyPrefs = AppLocalePreferences(createDesktopLocaleDataStore(legacyFile))
            legacyPrefs.setLanguage(AppLanguage.Chinese)

            val appPaths = AppPaths(baseDir = File(tempDir, "appdata"))
            val migratedStore = openDesktopLocaleDataStore(appPaths = appPaths, legacyFile = legacyFile)
            val migratedPrefs = AppLocalePreferences(migratedStore)
            assertEquals(AppLanguage.Chinese, migratedPrefs.storedLanguage.first())
            assertTrue(File(appPaths.dataStorePath(DESKTOP_LOCALE_STORE_NAME)).isFile)

            migratedPrefs.setLanguage(AppLanguage.English)
            val reopenedPrefs = AppLocalePreferences(
                openDesktopLocaleDataStore(appPaths = appPaths, legacyFile = legacyFile),
            )
            assertEquals(AppLanguage.English, reopenedPrefs.storedLanguage.first())
        } finally {
            applyPlatformLocale(AppLanguage.System)
            Locale.setDefault(previousLocale)
            tempDir.deleteRecursively()
        }
    }
}

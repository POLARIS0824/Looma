package com.example.looma.desktop

import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.AppLocalePreferences
import com.example.looma.core.locale.DESKTOP_LOCALE_STORE_NAME
import com.example.looma.core.locale.applyPlatformLocale
import com.example.looma.core.locale.createDesktopLocaleDataStore
import com.example.looma.core.locale.openDesktopLocaleDataStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.ui.theme.ThemePreset
import com.example.looma.core.vault.VaultProblem
import com.example.looma.core.vault.VaultStatus
import com.example.looma.feature.search.data.weave.WeaveFeedbackState
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopBootstrapTest {
    @Test
    fun desktopGraphCreatesAndIndexesNotesWithoutAndroid() = runTest {
        val tempDir = Files.createTempDirectory("looma-desktop-test").toFile()
        val appDataDir = Files.createTempDirectory("looma-desktop-appdata").toFile()
        try {
            val (graph, _) = createDesktopGraph(
                vaultDirectory = tempDir,
                appPaths = AppPaths(baseDir = appDataDir),
            )
            try {
                assertNotNull(graph.httpClient)
                assertNotNull(graph.s3Client)
                val created = graph.notes.create(
                    title = "Desktop Note",
                    content = "# Desktop Note\n\nHello from KMP #desktop",
                )
                val listing = graph.noteIndex.refresh(force = true)
                assertEquals(1, listing.items.size)
                assertEquals(created.id, listing.items.single().id)
                assertEquals("Desktop Note", listing.items.single().title)
                assertEquals(setOf("desktop"), listing.items.single().tags)
            } finally {
                graph.httpClient.close()
                graph.appScope.cancel()
            }
        } finally {
            tempDir.deleteRecursively()
            appDataDir.deleteRecursively()
        }
    }

    @Test
    fun persistedVaultTakesPrecedenceOverDefaultAndPreservesUnavailableVault() = runTest {
        val rootDir = Files.createTempDirectory("looma-vault-precedence").toFile()
        val appPaths = AppPaths(baseDir = File(rootDir, "appdata"))
        val defaultVaultDir = File(rootDir, "default-vault")
        val customVaultDir = File(rootDir, "custom-vault").apply { mkdirs() }
        try {
            val (firstGraph, firstProvider) = createDesktopGraph(
                defaultVaultDirectory = defaultVaultDir,
                appPaths = appPaths,
            )
            try {
                assertEquals(defaultVaultDir.canonicalPath, firstProvider.requireCurrentVault().rootPath)
                firstProvider.connect(customVaultDir)
                assertEquals(customVaultDir.canonicalPath, firstProvider.requireCurrentVault().rootPath)
            } finally {
                firstGraph.httpClient.close()
                firstGraph.appScope.cancel()
            }

            val (secondGraph, secondProvider) = createDesktopGraph(
                defaultVaultDirectory = defaultVaultDir,
                appPaths = appPaths,
            )
            try {
                assertEquals(customVaultDir.canonicalPath, secondProvider.requireCurrentVault().rootPath)
            } finally {
                secondGraph.httpClient.close()
                secondGraph.appScope.cancel()
            }

            assertTrue(customVaultDir.deleteRecursively())

            val (thirdGraph, thirdProvider) = createDesktopGraph(
                defaultVaultDirectory = defaultVaultDir,
                appPaths = appPaths,
            )
            try {
                val status = thirdProvider.status.filter { it !is VaultStatus.Checking }.first()
                assertTrue(status is VaultStatus.Unavailable)
                val unavailable = status as VaultStatus.Unavailable
                assertEquals(customVaultDir.canonicalPath, unavailable.vault.rootPath)
                assertEquals(VaultProblem.Missing, unavailable.problem)
            } finally {
                thirdGraph.httpClient.close()
                thirdGraph.appScope.cancel()
            }
        } finally {
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun localeStoreMigratesLegacyPathIntoAppPathsDataStore() = runTest {
        val previousLocale = Locale.getDefault()
        val rootDir = Files.createTempDirectory("looma-bootstrap-locale").toFile()
        try {
            val legacyFile = File(File(rootDir, ".looma"), "$DESKTOP_LOCALE_STORE_NAME.preferences_pb")
            val legacyPrefs = AppLocalePreferences(createDesktopLocaleDataStore(legacyFile))
            legacyPrefs.setLanguage(AppLanguage.Chinese)

            val appPaths = AppPaths(baseDir = File(rootDir, "appdata"))
            val appLocale = AppLocalePreferences(openDesktopLocaleDataStore(appPaths, legacyFile))
            assertEquals(AppLanguage.Chinese, appLocale.storedLanguage.first())
            assertTrue(File(appPaths.dataStorePath(DESKTOP_LOCALE_STORE_NAME)).isFile)
        } finally {
            applyPlatformLocale(AppLanguage.System)
            Locale.setDefault(previousLocale)
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun desktopGraphWiresAppearancePreferencesAndSearchStores() = runTest {
        val tempDir = Files.createTempDirectory("looma-desktop-graph-vault").toFile()
        val appDataDir = Files.createTempDirectory("looma-desktop-graph-appdata").toFile()
        val appPaths = AppPaths(baseDir = appDataDir)
        try {
            val (graph, _) = createDesktopGraph(
                vaultDirectory = tempDir,
                appPaths = appPaths,
            )
            try {
                val appearancePreferences = requireNotNull(graph.appearancePreferences)
                assertNotNull(graph.searchDatabase)
                val searchHistory = requireNotNull(graph.searchHistoryRepository)
                val weaveFeedback = requireNotNull(graph.weaveFeedbackStore)

                appearancePreferences.setDynamicColor(false)
                appearancePreferences.setThemePreset(ThemePreset.Teal)
                val savedAppearance = appearancePreferences.appearance.first()
                assertFalse(savedAppearance.dynamicColor)
                assertEquals(ThemePreset.Teal, savedAppearance.themePreset)
                assertTrue(savedAppearance.isLoaded)
                assertTrue(File(appPaths.dataStorePath("looma_appearance")).isFile)

                searchHistory.record("KMP Search")
                assertEquals(listOf("KMP Search"), searchHistory.recent())

                val sourceNote = graph.notes.create(title = "Source", content = "# Source")
                val targetNote = graph.notes.create(title = "Target", content = "# Target")
                assertTrue(weaveFeedback.togglePin(sourceNote.id, targetNote.id.path))
                assertEquals(
                    mapOf(targetNote.id.path to WeaveFeedbackState.Pinned),
                    weaveFeedback.feedbackFor(sourceNote.id),
                )
            } finally {
                graph.close()
                graph.appScope.cancel()
            }
        } finally {
            tempDir.deleteRecursively()
            appDataDir.deleteRecursively()
        }
    }
}

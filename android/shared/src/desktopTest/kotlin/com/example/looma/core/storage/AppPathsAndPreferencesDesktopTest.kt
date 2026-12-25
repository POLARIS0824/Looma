package com.example.looma.core.storage

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppPathsAndPreferencesDesktopTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("looma-apppaths-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun resolvesWindowsAndUnixAppDataDirectories() {
        val winWithEnv = AppPaths.defaultDesktopAppDataDir(
            osName = "Windows 11",
            localAppData = "C:\\Users\\Alice\\AppData\\Local",
            xdgDataHome = null,
            userHome = "C:\\Users\\Alice",
        )
        assertTrue(winWithEnv.path.endsWith("Looma"))
        assertTrue(winWithEnv.path.contains("AppData"))

        val linuxWithXdg = AppPaths.defaultDesktopAppDataDir(
            osName = "Linux",
            localAppData = null,
            xdgDataHome = "/tmp/xdg-data",
            userHome = "/home/alice",
        )
        assertEquals(File("/tmp/xdg-data", "Looma"), linuxWithXdg)

        val macDefault = AppPaths.defaultDesktopAppDataDir(
            osName = "Mac OS X",
            localAppData = null,
            xdgDataHome = null,
            userHome = "/Users/alice",
        )
        assertEquals(File("/Users/alice/Library/Application Support/Looma"), macDefault)
    }

    @Test
    fun dataStoreAndVaultRepositoryPersistAcrossInstances() = runBlocking {
        val appPaths = AppPaths(File(tempDir, "appdata"))
        val store = LoomaPreferencesDataStore.getOrCreate(appPaths, "test_prefs")
        val key = stringPreferencesKey("greeting")
        store.edit { it[key] = "hello" }
        assertEquals("hello", store.data.first()[key])
        assertTrue(File(appPaths.dataStorePath("test_prefs")).isFile)

        val vaultDir = File(tempDir, "my-vault").apply { mkdirs() }
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo1 = VaultRepository(appPaths, VaultStorageAccess(), scope1)
            assertNull(repo1.connect(vaultDir))
            val connected = repo1.requireCurrentVault()
            assertEquals(vaultDir.canonicalPath, connected.rootPath)

            val repo2 = VaultRepository(appPaths, VaultStorageAccess(), scope2)
            val reloaded = repo2.requireCurrentVault()
            assertEquals(connected.id, reloaded.id)
            assertEquals(connected.rootPath, reloaded.rootPath)
        } finally {
            scope1.cancel()
            scope2.cancel()
        }
    }
}

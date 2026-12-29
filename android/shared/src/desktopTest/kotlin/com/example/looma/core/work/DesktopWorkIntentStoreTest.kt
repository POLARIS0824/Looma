package com.example.looma.core.work

import com.example.looma.core.storage.AppPaths
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopWorkIntentStoreTest {

    @Test
    fun persistsUpsertsRemovesAndReloadsAcrossInstances() {
        val tempDir = Files.createTempDirectory("looma-work-intent-store-").toFile()
        try {
            val appPaths = AppPaths(tempDir)
            val store1 = DesktopWorkIntentStore(appPaths)
            assertTrue(store1.loadAll().isEmpty())

            val syncIntent = PersistedWorkIntent(
                key = "vault-sync-v1",
                kind = BackgroundWorkKind.Sync.name,
                title = "Vault 1",
                requiresNetwork = true,
                payload = mapOf("vaultId" to "v1", "vaultRootPath" to "/tmp/v1"),
                createdAtMillis = 100L,
            )
            val indexIntent = PersistedWorkIntent(
                key = "semantic-index-v1",
                kind = BackgroundWorkKind.SemanticIndex.name,
                title = "Vault 1",
                requiresNetwork = false,
                payload = mapOf("vaultId" to "v1", "incremental" to "true"),
                createdAtMillis = 200L,
            )
            store1.upsert(syncIntent)
            store1.upsert(indexIntent)

            val store2 = DesktopWorkIntentStore(appPaths)
            assertEquals(listOf(syncIntent, indexIntent), store2.loadAll())
            assertEquals(syncIntent, store2.get("vault-sync-v1"))
            assertEquals(BackgroundWorkKind.Sync, store2.get("vault-sync-v1")?.workKind())

            val updatedIndex = indexIntent.copy(payload = mapOf("vaultId" to "v1", "incremental" to "false"))
            store2.upsert(updatedIndex)
            assertEquals(listOf(syncIntent, updatedIndex), store1.loadAll())

            assertTrue(store2.remove("vault-sync-v1"))
            assertFalse(store2.remove("vault-sync-v1"))
            assertNull(store1.get("vault-sync-v1"))
            assertEquals(listOf(updatedIndex), store1.loadAll())

            store2.clear()
            assertTrue(store1.loadAll().isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun recoversGracefullyFromCorruptFile() {
        val tempDir = Files.createTempDirectory("looma-work-intent-corrupt-").toFile()
        try {
            val file = File(tempDir, "pending-work.json")
            file.writeText("{not-valid-json", Charsets.UTF_8)
            val store = DesktopWorkIntentStore(file)
            assertTrue(store.loadAll().isEmpty())

            val intent = PersistedWorkIntent(
                key = "vault-sync-v2",
                kind = BackgroundWorkKind.Sync.name,
                title = "Vault 2",
                requiresNetwork = true,
            )
            store.upsert(intent)
            assertEquals(listOf(intent), DesktopWorkIntentStore(file).loadAll())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

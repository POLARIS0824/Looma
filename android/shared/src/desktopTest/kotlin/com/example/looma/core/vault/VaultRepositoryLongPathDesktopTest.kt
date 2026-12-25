package com.example.looma.core.vault

import com.example.looma.core.storage.AppPaths
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultRepositoryLongPathDesktopTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun connectRejectsVaultRootExceedingMaxPathLength() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val appPaths = AppPaths(tempFolder.newFolder("app-data"))
            val storage = VaultStorageAccess()
            val repo = VaultRepository(appPaths, storage, scope, maxPathLength = 240)

            val shortVault = tempFolder.newFolder("short-vault")
            assertNull(repo.connect(shortVault))

            var deep = tempFolder.newFolder("deep-root")
            repeat(12) { idx ->
                deep = File(deep, "folder_segment_${idx}_12345678901234567890")
            }
            assertTrue(deep.mkdirs())
            assertTrue(deep.canonicalPath.length > 240)

            assertEquals(VaultProblem.PathTooLong, repo.connect(deep))
        } finally {
            scope.cancel()
        }
    }
}

package com.example.looma

import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.agent.data.local.GenerationModelCatalog
import com.example.looma.feature.agent.data.local.LocalModelRepository
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoomaGraphTest {
    @Test
    fun constructsSharedServicesAndIndexesNotesOnPureJvm() = runTest {
        val root = Files.createTempDirectory("looma-graph-test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = Vault(VaultId("test-vault"), root.canonicalPath)
        val graph = LoomaGraph.create(
            object : LoomaPlatformBindings {
                override val appScope: CoroutineScope = scope
                override val vaults: VaultProvider = object : VaultProvider {
                    override suspend fun requireCurrentVault(): Vault = vault
                }

                override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort = InMemoryIndexStore(noteFiles)
            },
        )
        try {
            assertNotNull(graph.noteFiles)
            assertNotNull(graph.httpClient)
            assertNotNull(graph.s3Client)

            val created = graph.notes.create(
                title = "Shared Graph",
                content = "# Shared Graph\n\nLinks to [[Second Note]] #kmp",
            )
            val second = graph.notes.create(
                title = "Second Note",
                content = "# Second Note",
            )

            val listing = graph.noteIndex.refresh(force = true)
            assertEquals(2, listing.items.size)

            val wiki = graph.noteIndex.wikiContext(second.id)
            assertEquals(listOf(created.id), wiki.backlinks.map { it.id })
        } finally {
            graph.httpClient.close()
            scope.cancel()
            root.deleteRecursively()
        }
    }

    @Test
    fun localAiCapabilitiesEnforceAndroidCatalogIsolationVsDesktopDisabling() = runTest {
        val root = Files.createTempDirectory("looma-graph-capabilities-test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = Vault(VaultId("cap-vault"), root.canonicalPath)
        val memoryMonitor = object : SystemMemoryMonitor {
            override fun totalRamBytes(): Long = 16L * 1024 * 1024 * 1024
            override fun isLowMemoryDevice(): Boolean = false
            override fun registerPressureListener(listener: () -> Unit): AutoCloseable = AutoCloseable {}
        }
        var androidCreateCalled = false
        val androidStyleGraph = LoomaGraph.create(
            object : LoomaPlatformBindings {
                override val appScope: CoroutineScope = scope
                override val vaults: VaultProvider = object : VaultProvider {
                    override suspend fun requireCurrentVault(): Vault = vault
                }
                override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort = InMemoryIndexStore(noteFiles)
                override fun createLocalModelRepository(): LocalModelRepository? {
                    androidCreateCalled = true
                    return null
                }
            },
        )
        var desktopCreateCalled = false
        val desktopStyleGraph = LoomaGraph.create(
            object : LoomaPlatformBindings {
                override val appScope: CoroutineScope = scope
                override val vaults: VaultProvider = object : VaultProvider {
                    override suspend fun requireCurrentVault(): Vault = vault
                }
                override val localAiCapabilities: LocalAiCapabilities = LocalAiCapabilities(
                    bundledModelDownloads = false,
                    httpInferenceEndpoint = true,
                    httpEmbeddingEndpoint = true,
                )
                override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort = InMemoryIndexStore(noteFiles)
                override fun createLocalModelRepository(): LocalModelRepository? {
                    desktopCreateCalled = true
                    return null
                }
            },
        )
        try {
            assertTrue(androidStyleGraph.localAiCapabilities.bundledModelDownloads)
            assertFalse(androidStyleGraph.localAiCapabilities.httpInferenceEndpoint)
            assertFalse(androidStyleGraph.localAiCapabilities.httpEmbeddingEndpoint)
            androidStyleGraph.localModelRepository
            assertTrue(androidCreateCalled)
            val catalogSpecs = GenerationModelCatalog(memoryMonitor).models
            assertTrue(catalogSpecs.isNotEmpty())
            assertTrue(catalogSpecs.all { it.file.fileName.endsWith(".litertlm") })

            assertFalse(desktopStyleGraph.localAiCapabilities.bundledModelDownloads)
            assertTrue(desktopStyleGraph.localAiCapabilities.httpInferenceEndpoint)
            assertTrue(desktopStyleGraph.localAiCapabilities.httpEmbeddingEndpoint)
            assertNull(desktopStyleGraph.localModelRepository)
            assertFalse(desktopCreateCalled)
        } finally {
            androidStyleGraph.close()
            desktopStyleGraph.close()
            scope.cancel()
            root.deleteRecursively()
        }
    }
}

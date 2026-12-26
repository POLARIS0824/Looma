package com.example.looma.desktop

import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.PickedMedia
import com.example.looma.feature.search.api.NoteSearchOutcome
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopGraphWiringTest {
    @Test
    fun wiresSharedFeatureDataLayersSingleWorkRunnerAndCleanClose() = runTest {
        val tempRoot = Files.createTempDirectory("looma-desktop-wiring-test").toFile()
        val vaultDir = File(tempRoot, "vault").apply { mkdirs() }
        val appDataDir = File(tempRoot, "appdata").apply { mkdirs() }
        val appPaths = AppPaths(appDataDir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = scope,
            appPaths = appPaths,
        )
        try {
            val graph = desktopApp.graph
            val bindings = desktopApp.bindings

            assertSame(bindings.httpClient, graph.httpClient)
            assertNotNull(graph.keywordFtsStore)
            assertNotNull(graph.semanticSearch)
            assertNotNull(graph.syncRepository)
            assertNotNull(graph.imageBedPreferences)
            assertNotNull(graph.imageInserter)
            assertNotNull(graph.agentProviderRepository)
            assertNotNull(graph.localModelRepository)
            assertNotNull(graph.agentRuntime)

            bindings.localAiPreferences.save(
                DesktopLocalAiSettings(
                    inferenceBaseUrl = "http://127.0.0.1:11434/v1",
                    inferenceApiKey = "local-token",
                    inferenceModelIdOverride = "qwen3:8b",
                    inferenceThinkingModels = "qwen3:8b",
                    embeddingBaseUrl = "http://127.0.0.1:11434/v1",
                    embeddingModelId = "nomic-embed-text",
                    embeddingApiKey = "embed-token",
                    embeddingDimensions = 768,
                ),
            )
            val infConfig = bindings.localInferenceConfig()
            val embConfig = bindings.localEmbeddingConfig()
            assertNotNull(infConfig)
            assertEquals("http://127.0.0.1:11434/v1", infConfig!!.baseUrl)
            assertEquals("local-token", infConfig.apiKey)
            assertEquals("qwen3:8b", infConfig.modelIdOverride)
            assertTrue(bindings.localInferenceRuntime.supportsThinking("qwen3:8b"))
            assertNotNull(embConfig)
            assertEquals("nomic-embed-text", embConfig!!.modelId)
            assertEquals(768, embConfig.dimensions)
            assertTrue(bindings.embeddingRuntime.isReady)

            val note = graph.notes.create(
                title = "Desktop Wiring",
                content = "# Desktop Wiring\n\nFull-text search finds unique-token-xyz on Desktop.\n",
            )
            graph.noteIndex.refresh(force = true)

            val searchOutcome = graph.noteSearch.keyword("unique-token-xyz", limit = 10)
            assertTrue(searchOutcome is NoteSearchOutcome.Found)
            val hits = (searchOutcome as NoteSearchOutcome.Found).hits
            assertEquals(1, hits.size)
            assertEquals(note.id, hits.first().id)

            val pngHeader = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            )
            val insertResult = graph.imageInserter!!.insert(
                media = PickedMedia(bytes = pngHeader, displayName = "sample.png", mimeType = "image/png"),
                note = note.id,
            )
            assertTrue(insertResult is ImageInsertResult.Inserted)
            val snippet = (insertResult as ImageInsertResult.Inserted).snippet
            assertTrue(snippet.startsWith("![[") && snippet.endsWith(".png]]"))

            val reloadedPrefs = DesktopLocalAiPreferences(appPaths = appPaths, scope = scope)
            val reloaded = reloadedPrefs.loadInitial()
            assertEquals("http://127.0.0.1:11434/v1", reloaded.inferenceBaseUrl)
            assertEquals("local-token", reloaded.inferenceApiKey)
            assertEquals("nomic-embed-text", reloaded.embeddingModelId)
        } finally {
            desktopApp.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }
}

package com.example.looma.desktop

import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.localmodel.LocalHttpEmbeddingConfig
import com.example.looma.core.localmodel.LocalHttpInferenceConfig
import com.example.looma.core.storage.AppPaths
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DesktopLocalAiPreferencesTest {
    @Test
    fun persistsEncryptedCredentialsAndDelegatesSharedSettingsPort() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-local-ai-prefs-test").toFile()
        val dataDirA = File(tempRoot, "data-a").apply { mkdirs() }
        val dataDirB = File(tempRoot, "data-b").apply { mkdirs() }
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val httpClient = createLoomaHttpClient()

        try {
            val prefsA = DesktopLocalAiPreferences(appPaths = AppPaths(dataDirA), scope = scopeA)
            val portA = DesktopLocalHttpAiSettingsPort(
                preferences = prefsA,
                httpClient = httpClient,
                scope = scopeA,
            )

            val secretInferenceKey = "sk-local-inference-secret-987654"
            val secretEmbeddingKey = "sk-local-embedding-secret-123456"

            portA.saveInference(
                LocalHttpInferenceConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    apiKey = secretInferenceKey,
                    modelIdOverride = "qwen3:8b",
                    thinkingModels = "qwen3:8b, deepseek-r1",
                ),
            )
            portA.saveEmbedding(
                LocalHttpEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "nomic-embed-text",
                    apiKey = secretEmbeddingKey,
                    dimensions = 1024,
                ),
            )

            val updated = withTimeout(5_000) {
                portA.settings.first {
                    it.inference.baseUrl == "http://127.0.0.1:11434/v1" &&
                        it.embedding.modelId == "nomic-embed-text"
                }
            }
            assertEquals("qwen3:8b", updated.inference.modelIdOverride)
            assertEquals(secretInferenceKey, updated.inference.apiKey)
            assertEquals(1024, updated.embedding.dimensions)
            assertEquals(secretEmbeddingKey, updated.embedding.apiKey)

            val invalidResult = portA.testInference(
                LocalHttpInferenceConfig(
                    baseUrl = "ftp://invalid.local",
                    apiKey = secretInferenceKey,
                ),
            )
            assertTrue(invalidResult.isFailure)
            assertFalse(invalidResult.exceptionOrNull()?.message.orEmpty().contains(secretInferenceKey))

            val storedFiles = dataDirA.walkTopDown().filter { it.isFile && it.name.contains(DesktopLocalAiPreferences.STORE_NAME) }.toList()
            assertTrue(storedFiles.isNotEmpty())
            storedFiles.forEach { file ->
                val raw = file.readBytes().toString(Charsets.ISO_8859_1)
                assertFalse(raw.contains(secretInferenceKey))
                assertFalse(raw.contains(secretEmbeddingKey))
                val relative = file.relativeTo(dataDirA)
                val target = File(dataDirB, relative.path)
                target.parentFile?.mkdirs()
                file.copyTo(target, overwrite = true)
            }

            val prefsB = DesktopLocalAiPreferences(appPaths = AppPaths(dataDirB), scope = scopeB)
            val reloaded = prefsB.loadInitial()
            assertEquals("http://127.0.0.1:11434/v1", reloaded.inferenceBaseUrl)
            assertEquals(secretInferenceKey, reloaded.inferenceApiKey)
            assertEquals("qwen3:8b", reloaded.inferenceModelIdOverride)
            assertEquals("qwen3:8b, deepseek-r1", reloaded.inferenceThinkingModels)
            assertEquals("http://127.0.0.1:11434/v1", reloaded.embeddingBaseUrl)
            assertEquals("nomic-embed-text", reloaded.embeddingModelId)
            assertEquals(secretEmbeddingKey, reloaded.embeddingApiKey)
            assertEquals(1024, reloaded.embeddingDimensions)
        } finally {
            httpClient.close()
            scopeA.cancel()
            scopeB.cancel()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun validatesBaseUrlsOnSaveAndAllowsBlankClearing() = runBlocking {
        val tempRoot = Files.createTempDirectory("looma-desktop-local-ai-url-validation-test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val httpClient = createLoomaHttpClient()

        try {
            val prefs = DesktopLocalAiPreferences(appPaths = AppPaths(tempRoot), scope = scope)
            val port = DesktopLocalHttpAiSettingsPort(
                preferences = prefs,
                httpClient = httpClient,
                scope = scope,
            )

            val allowedUrls = listOf(
                "http://127.0.0.1:11434/v1",
                "http://localhost:11434/v1",
                "http://LOCALHOST:11434/v1",
                "http://[::1]:11434/v1",
                "https://example.com/v1",
            )
            for (url in allowedUrls) {
                port.saveInference(LocalHttpInferenceConfig(baseUrl = url))
                assertEquals(url, prefs.currentSettings().inferenceBaseUrl)

                port.saveEmbedding(LocalHttpEmbeddingConfig(baseUrl = url, modelId = "test-embed"))
                assertEquals(url, prefs.currentSettings().embeddingBaseUrl)
            }

            val rejectedUrls = listOf(
                "http://198.51.100.10:8080/v1",
                "http://user:pass@localhost:11434/v1",
                "https://example.com/v1?x=1",
                "https://example.com/v1#frag",
                "ftp://localhost:11434/v1",
            )
            for (url in rejectedUrls) {
                try {
                    port.saveInference(LocalHttpInferenceConfig(baseUrl = url))
                    fail("Expected saveInference to reject $url")
                } catch (_: IllegalArgumentException) {
                }
                assertEquals("https://example.com/v1", prefs.currentSettings().inferenceBaseUrl)

                try {
                    port.saveEmbedding(LocalHttpEmbeddingConfig(baseUrl = url, modelId = "test-embed"))
                    fail("Expected saveEmbedding to reject $url")
                } catch (_: IllegalArgumentException) {
                }
                assertEquals("https://example.com/v1", prefs.currentSettings().embeddingBaseUrl)
            }

            port.saveInference(LocalHttpInferenceConfig(baseUrl = "   "))
            assertEquals("", prefs.currentSettings().inferenceBaseUrl)

            port.saveEmbedding(LocalHttpEmbeddingConfig(baseUrl = "", modelId = ""))
            assertEquals("", prefs.currentSettings().embeddingBaseUrl)
        } finally {
            httpClient.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
    }
}

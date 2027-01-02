package com.example.looma.desktop

import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.localmodel.LocalHttpEmbeddingConfig
import com.example.looma.core.localmodel.LocalHttpInferenceConfig
import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.agent.data.local.LocalInferenceMessage
import com.example.looma.feature.agent.data.local.LocalInferenceRequest
import com.example.looma.feature.agent.data.local.LocalInferenceRole
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPlatformBindingsHttpClientTest {
    @Test
    fun defaultBindingsExposeDistinctHttpClientsAndCloseBoth() {
        val tempRoot = Files.createTempDirectory("looma-desktop-http-close-test").toFile()
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val bindings = DesktopPlatformBindings(
            appScope = scope,
            appPaths = appPaths,
        )
        try {
            assertEquals(300L, DesktopPlatformBindings.LOCAL_AI_READ_TIMEOUT_SECONDS)
            assertSame(bindings.httpClient, bindings.createHttpClient())
            assertNotSame(bindings.httpClient, bindings.localAiHttpClient)
            assertTrue(bindings.httpClient.isActive)
            assertTrue(bindings.localAiHttpClient.isActive)
        } finally {
            bindings.close()
            scope.cancel()
            tempRoot.deleteRecursively()
        }
        assertFalse(bindings.httpClient.isActive)
        assertFalse(bindings.localAiHttpClient.isActive)
    }

    @Test
    fun wiresLongTimeoutClientToLocalRuntimesAndDefaultClientToConnectivityChecks() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.createContext("/v1/chat/completions") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            Thread.sleep(1_300L)
            val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"slow-ok\"}}]}\n\ndata: [DONE]\n\n"
            val bytes = sse.toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/v1/embeddings") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            Thread.sleep(1_300L)
            val body = """{"data":[{"embedding":[0.6,0.8]}]}""".toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/v1/models") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            Thread.sleep(1_300L)
            val body = """{"data":[{"id":"local-model"}]}""".toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()

        val tempRoot = Files.createTempDirectory("looma-desktop-http-routing-test").toFile()
        val appPaths = AppPaths(File(tempRoot, "appdata").apply { mkdirs() })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val shortClient = createLoomaHttpClient(readTimeoutSeconds = 1L)
        val longClient = createLoomaHttpClient(readTimeoutSeconds = 5L)
        val baseUrl = "http://127.0.0.1:${server.address.port}/v1"

        val bindings = DesktopPlatformBindings(
            appScope = scope,
            appPaths = appPaths,
            httpClient = shortClient,
            localAiHttpClient = longClient,
        )
        try {
            bindings.localAiPreferences.save(
                DesktopLocalAiSettings(
                    inferenceBaseUrl = baseUrl,
                    inferenceModelIdOverride = "local-model",
                    embeddingBaseUrl = baseUrl,
                    embeddingModelId = "local-embed",
                    embeddingDimensions = 2,
                ),
            )

            assertSame(shortClient, bindings.createHttpClient())

            val chunks = bindings.localInferenceRuntime.stream(
                LocalInferenceRequest(
                    modelId = "local-model",
                    systemInstruction = null,
                    history = emptyList(),
                    lastMessage = LocalInferenceMessage(role = LocalInferenceRole.USER, text = "hello"),
                    toolDescriptions = emptyList(),
                    effort = com.example.looma.feature.agent.domain.ThinkingEffort.OFF,
                ),
            ).toList()
            assertEquals("slow-ok", chunks.joinToString("") { it.text })

            val vector = bindings.embeddingRuntime.query("hello")
            assertEquals(2, vector.size)

            val settingsPort = bindings.createLocalHttpAiSettingsPort()
            val inferenceCheck = settingsPort.testInference(
                LocalHttpInferenceConfig(
                    baseUrl = baseUrl,
                    modelIdOverride = "local-model",
                ),
            )
            assertTrue(inferenceCheck.isFailure)

            val embeddingCheck = settingsPort.testEmbedding(
                LocalHttpEmbeddingConfig(
                    baseUrl = baseUrl,
                    modelId = "local-embed",
                    dimensions = 2,
                ),
            )
            assertTrue(embeddingCheck.isFailure)
        } finally {
            bindings.close()
            scope.cancel()
            server.stop(0)
            executor.shutdownNow()
            tempRoot.deleteRecursively()
        }

        assertFalse(shortClient.isActive)
        assertFalse(longClient.isActive)
    }
}

package com.example.looma.feature.agent.data

import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.feature.agent.data.local.DesktopLocalAiConnectionTester
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLocalAiConnectionTesterTest {
    @Test
    fun testInferenceSucceedsOnModelsEndpoint() = runTest {
        val client = HttpClient(
            MockEngine { request ->
                assertEquals("/v1/models", request.url.encodedPath)
                assertEquals("Bearer secret-inf-key", request.headers[HttpHeaders.Authorization])
                respond(
                    content = """{"data":[{"id":"qwen3:8b"},{"id":"gemma3:4b"}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        try {
            val result = DesktopLocalAiConnectionTester.testInference(
                httpClient = client,
                config = DesktopLocalInferenceConfig(
                    baseUrl = "http://127.0.0.1:11434/v1/",
                    apiKey = "secret-inf-key",
                ),
            )
            assertTrue(result.isSuccess)
            assertTrue(result.getOrThrow().contains("2 models"))
        } finally {
            client.close()
        }
    }

    @Test
    fun testInferenceFallsBackToChatCompletionsOn404() = runTest {
        val seenPaths = mutableListOf<String>()
        val client = HttpClient(
            MockEngine { request ->
                seenPaths += request.url.encodedPath
                if (request.url.encodedPath.endsWith("/models")) {
                    respond(content = "Not Found", status = HttpStatusCode.NotFound)
                } else {
                    respond(
                        content = """{"choices":[{"message":{"role":"assistant","content":"ok"}}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            },
        )
        try {
            val result = DesktopLocalAiConnectionTester.testInference(
                httpClient = client,
                config = DesktopLocalInferenceConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelIdOverride = "llama3",
                ),
            )
            assertTrue(result.isSuccess)
            assertEquals(listOf("/v1/models", "/v1/chat/completions"), seenPaths)
        } finally {
            client.close()
        }
    }

    @Test
    fun testInferenceRedactsApiKeyOnNetworkFailure() = runTest {
        val secret = "sk-super-secret-token-12345"
        val client = HttpClient(
            MockEngine { _ ->
                throw IOException("Connection refused with key $secret")
            },
        )
        try {
            val result = DesktopLocalAiConnectionTester.testInference(
                httpClient = client,
                config = DesktopLocalInferenceConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    apiKey = secret,
                ),
            )
            assertTrue(result.isFailure)
            val message = result.exceptionOrNull()?.message.orEmpty()
            assertFalse(message.contains(secret))
            assertTrue(message.contains("[REDACTED]"))
        } finally {
            client.close()
        }
    }

    @Test
    fun testEmbeddingReportsDetectedDimensionsAndValidatesErrors() = runTest {
        val client = HttpClient(
            MockEngine { request ->
                assertEquals("/v1/embeddings", request.url.encodedPath)
                respond(
                    content = """{"data":[{"embedding":[0.1,0.2,0.3,0.4]}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        try {
            val matched = DesktopLocalAiConnectionTester.testEmbedding(
                httpClient = client,
                config = DesktopEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "nomic-embed-text",
                    dimensions = 4,
                ),
            )
            assertTrue(matched.isSuccess)
            assertEquals(4, matched.getOrThrow().dimensions)
            assertTrue(matched.getOrThrow().message.contains("4d vector"))

            val mismatched = DesktopLocalAiConnectionTester.testEmbedding(
                httpClient = client,
                config = DesktopEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "nomic-embed-text",
                    dimensions = 768,
                ),
            )
            assertTrue(mismatched.isSuccess)
            assertEquals(4, mismatched.getOrThrow().dimensions)
            assertTrue(mismatched.getOrThrow().message.contains("configured 768d"))
        } finally {
            client.close()
        }
    }

    @Test
    fun testEmbeddingRejectsUnauthorizedAndRedactsSecretOnFailure() = runTest {
        val secret = "embed-secret-999"
        val authClient = HttpClient(
            MockEngine { _ ->
                respond(content = "Unauthorized", status = HttpStatusCode.Unauthorized)
            },
        )
        val failClient = HttpClient(
            MockEngine { _ ->
                throw IOException("TLS failed for $secret")
            },
        )
        try {
            val authResult = DesktopLocalAiConnectionTester.testEmbedding(
                httpClient = authClient,
                config = DesktopEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "nomic-embed-text",
                    apiKey = secret,
                ),
            )
            assertTrue(authResult.isFailure)
            assertTrue(authResult.exceptionOrNull()?.message.orEmpty().contains("401"))
            assertFalse(authResult.exceptionOrNull()?.message.orEmpty().contains(secret))

            val failResult = DesktopLocalAiConnectionTester.testEmbedding(
                httpClient = failClient,
                config = DesktopEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "nomic-embed-text",
                    apiKey = secret,
                ),
            )
            assertTrue(failResult.isFailure)
            assertFalse(failResult.exceptionOrNull()?.message.orEmpty().contains(secret))
        } finally {
            authClient.close()
            failClient.close()
        }
    }

    @Test
    fun allowsLoopbackHttpAndRemoteHttpsEndpoints() = runTest {
        val allowedUrls = listOf(
            "http://127.0.0.1:11434/v1",
            "http://localhost:11434/v1",
            "http://LOCALHOST:11434/v1",
            "http://[::1]:11434/v1",
            "https://example.com/v1",
        )
        val client = HttpClient(
            MockEngine { request ->
                if (request.url.encodedPath.endsWith("/models")) {
                    respond(
                        content = """{"data":[{"id":"qwen3:8b"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                } else {
                    respond(
                        content = """{"data":[{"embedding":[0.1,0.2,0.3,0.4]}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            },
        )
        try {
            for (url in allowedUrls) {
                val infResult = DesktopLocalAiConnectionTester.testInference(
                    httpClient = client,
                    config = DesktopLocalInferenceConfig(baseUrl = url, apiKey = "sk-test-inert"),
                )
                assertTrue("Expected inference to allow $url", infResult.isSuccess)

                val embResult = DesktopLocalAiConnectionTester.testEmbedding(
                    httpClient = client,
                    config = DesktopEmbeddingConfig(
                        baseUrl = url,
                        modelId = "nomic-embed-text",
                        apiKey = "sk-test-inert",
                        dimensions = 4,
                    ),
                )
                assertTrue("Expected embedding to allow $url", embResult.isSuccess)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun rejectsRemoteHttpAndMalformedUrlsWithoutSendingRequests() = runTest {
        val rejectedUrls = listOf(
            "http://198.51.100.10:8080/v1",
            "http://user:pass@localhost:11434/v1",
            "https://example.com/v1?x=1",
            "https://example.com/v1#frag",
            "ftp://localhost:11434/v1",
            "file:///etc/passwd",
            "ws://localhost:11434/v1",
            "http://localhost.evil.com:11434/v1",
            "https://example.com/" + "a".repeat(2050),
            "   ",
        )
        val requestCount = AtomicInteger(0)
        val client = HttpClient(
            MockEngine { _ ->
                requestCount.incrementAndGet()
                respond(
                    content = """{"data":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        try {
            for (url in rejectedUrls) {
                val infResult = DesktopLocalAiConnectionTester.testInference(
                    httpClient = client,
                    config = DesktopLocalInferenceConfig(baseUrl = url, apiKey = "sk-test-inert-inf"),
                )
                assertTrue("Expected inference to reject $url", infResult.isFailure)
                assertTrue(infResult.exceptionOrNull() is IllegalArgumentException)

                val embResult = DesktopLocalAiConnectionTester.testEmbedding(
                    httpClient = client,
                    config = DesktopEmbeddingConfig(
                        baseUrl = url,
                        modelId = "test-embed",
                        apiKey = "sk-test-inert-emb",
                        dimensions = 4,
                    ),
                )
                assertTrue("Expected embedding to reject $url", embResult.isFailure)
                assertTrue(embResult.exceptionOrNull() is IllegalArgumentException)
            }
            assertEquals(0, requestCount.get())
        } finally {
            client.close()
        }
    }
}

package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class ProviderRequestRegressionTest {
    @Before
    fun requireReproEnv() {
        assumeTrue("set LOOMA_REPRO_BUGS=1 to run bug reproduction tests", System.getenv("LOOMA_REPRO_BUGS") == "1")
    }

    @Test
    fun invalidGeminiApiKeyIsClassifiedAsAuthenticationFailure() = runTest {
        val http = geminiClient {
            respond(
                content = errorBody(
                    code = 400,
                    status = "API_KEY_INVALID",
                    message = "API key not valid. Please pass a valid API key.",
                ),
                status = HttpStatusCode.BadRequest,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val failure = try {
            GeminiContentModel(http, binding())
                .generateContent(request(listOf(Content(role = Role.USER, parts = listOf(Part(text = "hi"))))), stream = false)
                .toList()
            null
        } catch (error: ModelRequestException) {
            error.failure
        } finally {
            http.close()
        }
        assertEquals(AgentFailure.AUTHENTICATION, failure)
    }

    @Test
    fun invalidArgumentGeminiErrorRemainsRequestRejected() = runTest {
        val http = geminiClient {
            respond(
                content = errorBody(
                    code = 400,
                    status = "INVALID_ARGUMENT",
                    message = "Invalid JSON payload received.",
                ),
                status = HttpStatusCode.BadRequest,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val failure = try {
            GeminiContentModel(http, binding())
                .generateContent(request(listOf(Content(role = Role.USER, parts = listOf(Part(text = "hi"))))), stream = false)
                .toList()
            null
        } catch (error: ModelRequestException) {
            error.failure
        } finally {
            http.close()
        }
        assertEquals(AgentFailure.REQUEST_REJECTED, failure)
    }

    @Test
    fun signedTextPartSignatureIsReplayedInGeminiRequest() = runTest {
        var capturedBody: String? = null
        val http = geminiClient { httpRequest ->
            capturedBody = httpRequest.body.toByteArray().toString(Charsets.UTF_8)
            respond(
                content = sseResponse(JSONObject().put("text", "ok")),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        }
        val contents = listOf(
            Content(role = Role.USER, parts = listOf(Part(text = "hi"))),
            Content(
                role = Role.MODEL,
                parts = listOf(
                    Part(
                        text = "earlier answer",
                        thoughtSignature = "sig-text".toByteArray(Charsets.UTF_8),
                    ),
                ),
            ),
        )
        GeminiContentModel(http, binding())
            .generateContent(request(contents), stream = false)
            .toList()
        http.close()

        val requestContents = JSONObject(requireNotNull(capturedBody)).getJSONArray("contents")
        val signatures = (0 until requestContents.length())
            .map { requestContents.getJSONObject(it) }
            .filter { it.optString("role") == "model" }
            .flatMap { content ->
                val parts = content.optJSONArray("parts") ?: JSONArray()
                (0 until parts.length())
                    .map { parts.getJSONObject(it) }
                    .filter { it.optString("text") == "earlier answer" }
                    .map { it.optString("thoughtSignature") }
            }
        assertEquals(listOf("sig-text"), signatures)
    }

    @Test
    fun signedTextPartSignatureIsPreservedInGeminiResponse() = runTest {
        val http = geminiClient {
            respond(
                content = sseResponse(JSONObject().put("text", "ok").put("thoughtSignature", "sig-response")),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        }
        val responses = GeminiContentModel(http, binding())
            .generateContent(request(listOf(Content(role = Role.USER, parts = listOf(Part(text = "hi"))))), stream = false)
            .toList()
        http.close()

        val content = responses.last { !it.partial }.content
        val textParts = content?.parts.orEmpty().filter { it.text == "ok" }
        assertEquals(1, textParts.size)
        assertEquals("sig-response", textParts.single().thoughtSignature?.toString(Charsets.UTF_8))
    }

    private fun binding(): AgentModelBinding = AgentModelBinding(
        connection = ProviderConnection(
            id = "c",
            name = "Gemini",
            preset = ProviderPreset.GEMINI,
            protocol = ProviderProtocol.GEMINI_CONTENT,
            baseUrl = "https://gemini.example",
            apiKey = "bad",
        ),
        modelId = "gemini-2.5-flash",
        effort = ThinkingEffort.OFF,
        sessionId = "s",
    )

    private fun request(contents: List<Content>): LlmRequest = LlmRequest(contents = contents)

    private fun geminiClient(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): HttpClient {
        val engine = MockEngine { httpRequest -> handler(httpRequest) }
        return HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
        }
    }

    private fun errorBody(code: Int, status: String, message: String): String = JSONObject()
        .put(
            "error",
            JSONObject()
                .put("code", code)
                .put("message", message)
                .put("status", status),
        )
        .toString()

    private fun sseResponse(vararg parts: JSONObject): String {
        val payload = JSONObject()
            .put(
                "candidates",
                JSONArray().put(
                    JSONObject()
                        .put(
                            "content",
                            JSONObject()
                                .put("role", "model")
                                .put("parts", JSONArray(parts.toList())),
                        )
                        .put("finishReason", "STOP"),
                ),
            )
        return "data: $payload\n\n"
    }
}

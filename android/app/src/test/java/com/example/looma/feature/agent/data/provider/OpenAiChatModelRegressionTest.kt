package com.example.looma.feature.agent.data.provider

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
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OpenAiChatModelRegressionTest {
    @Test
    fun reasoningModelSendsEffortAndParsesReasoningContent() = runTest {
        var capturedBody: String? = null
        var capturedAuth: String? = null
        var capturedPath: String? = null
        val http = openAiClient { request ->
            capturedBody = request.body.toByteArray().toString(Charsets.UTF_8)
            capturedAuth = request.headers[HttpHeaders.Authorization]
            capturedPath = request.url.encodedPath
            respond(
                content = thinkingSseResponse(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        }
        val responses = OpenAiChatModel(http, binding("gpt-5.1", ThinkingEffort.HIGH))
            .generateContent(request(), stream = false)
            .toList()
        http.close()

        val body = JSONObject(requireNotNull(capturedBody))
        assertEquals("gpt-5.1", body.getString("model"))
        assertEquals("high", body.getString("reasoning_effort"))
        assertFalse(body.has("temperature"))
        assertEquals("Bearer sk-test", capturedAuth)
        assertEquals("/v1/chat/completions", capturedPath)

        val content = requireNotNull(responses.last().content)
        val reasoning = content.parts.single { it.thought == true }
        assertEquals("think", reasoning.text)
        val visible = content.parts.single { it.thought != true && it.text == "answer" }
        assertEquals("answer", visible.text)
    }

    @Test
    fun offEffortAndNonThinkingModelChooseCompatibleParameters() = runTest {
        val thinkingOff = captureBody("gpt-5.1", ThinkingEffort.OFF)
        assertEquals("minimal", thinkingOff.getString("reasoning_effort"))
        assertFalse(thinkingOff.has("temperature"))

        val nonThinking = captureBody("gpt-4o", ThinkingEffort.HIGH)
        assertFalse(nonThinking.has("reasoning_effort"))
        assertEquals(0.0, nonThinking.getDouble("temperature"), 0.0)
    }

    private suspend fun captureBody(modelId: String, effort: ThinkingEffort): JSONObject {
        var capturedBody: String? = null
        val http = openAiClient { request ->
            capturedBody = request.body.toByteArray().toString(Charsets.UTF_8)
            respond(
                content = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        }
        try {
            OpenAiChatModel(http, binding(modelId, effort))
                .generateContent(request(), stream = false)
                .toList()
        } finally {
            http.close()
        }
        return JSONObject(requireNotNull(capturedBody))
    }

    private fun binding(modelId: String, effort: ThinkingEffort): AgentModelBinding = AgentModelBinding(
        connection = ProviderConnection(
            id = "c",
            name = "OpenAI",
            preset = ProviderPreset.OPENAI,
            protocol = ProviderProtocol.OPENAI_CHAT,
            baseUrl = "https://api.openai.com/v1",
            apiKey = "sk-test",
        ),
        modelId = modelId,
        effort = effort,
        sessionId = "s",
    )

    private fun request(): LlmRequest = LlmRequest(
        contents = listOf(Content(role = Role.USER, parts = listOf(Part(text = "hi")))),
    )

    private fun openAiClient(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): HttpClient {
        val engine = MockEngine { request -> handler(request) }
        return HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
        }
    }

    private fun thinkingSseResponse(): String = buildString {
        append("data: ")
        append(
            JSONObject().put(
                "choices",
                JSONArray().put(
                    JSONObject().put(
                        "delta",
                        JSONObject().put("reasoning_content", "think"),
                    ),
                ),
            ),
        )
        append("\n\n")
        append("data: ")
        append(
            JSONObject().put(
                "choices",
                JSONArray().put(
                    JSONObject().put(
                        "delta",
                        JSONObject().put("content", "answer"),
                    ),
                ),
            ),
        )
        append("\n\n")
        append("data: ")
        append(
            JSONObject().put(
                "choices",
                JSONArray().put(
                    JSONObject()
                        .put("delta", JSONObject())
                        .put("finish_reason", "stop"),
                ),
            ),
        )
        append("\n\ndata: [DONE]\n\n")
    }
}

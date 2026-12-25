package com.example.looma.feature.agent.data

import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.feature.agent.data.local.GenerationModelCatalog
import com.example.looma.feature.agent.data.provider.AgentModelBinding
import com.example.looma.feature.agent.data.provider.AnthropicMessagesModel
import com.example.looma.feature.agent.data.provider.GeminiContentModel
import com.example.looma.feature.agent.data.provider.OpenAiChatModel
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderAndCatalogKmpTest {
    @Test
    fun generationModelCatalogLoadsBundledJsonAndChecksDeviceRam() {
        val lowRamMonitor = FakeMemoryMonitor(totalRam = 2L * 1024 * 1024 * 1024)
        val highRamMonitor = FakeMemoryMonitor(totalRam = 16L * 1024 * 1024 * 1024)

        val lowRamCatalog = GenerationModelCatalog(lowRamMonitor)
        val highRamCatalog = GenerationModelCatalog(highRamMonitor)

        assertTrue(lowRamCatalog.models.isNotEmpty())
        val firstModel = lowRamCatalog.models.first()
        assertTrue(highRamCatalog.fitsDevice(firstModel))
        val constrainedModel = lowRamCatalog.models.firstOrNull { it.minRamBytes > 2L * 1024 * 1024 * 1024 }
        if (constrainedModel != null) {
            assertFalse(lowRamCatalog.fitsDevice(constrainedModel))
        }
    }

    @Test
    fun localModelSessionEvictsOtherModelAndRespondsToLowMemoryCallback() = runTest {
        val monitor = FakeMemoryMonitor(totalRam = 4L * 1024 * 1024 * 1024)
        val session = LocalModelSession(monitor)
        val genCloses = AtomicInteger(0)
        val embedCloses = AtomicInteger(0)

        session.use(LocalModelSession.Model.Generation, 60_000L, { genCloses.incrementAndGet() }) {
            "gen"
        }
        assertEquals(0, genCloses.get())

        session.use(LocalModelSession.Model.Embedding, 60_000L, { embedCloses.incrementAndGet() }) {
            "embed"
        }
        assertEquals(1, genCloses.get())
        assertEquals(0, embedCloses.get())

        monitor.triggerLowMemory()
        val deadline = System.currentTimeMillis() + 2_000L
        while (embedCloses.get() == 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertEquals(1, embedCloses.get())
    }

    @Test
    fun openAiChatModelStreamsReasoningTextAndToolCalls() = runTest {
        val sse = buildString {
            append("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"Planning step\"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"content\":\"Hello \"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"content\":\"world\"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"function\":{\"name\":\"search_notes\",\"arguments\":\"{\\\"query\\\":\\\"kmp\\\"}\"}}]}}]}\n\n")
            append("data: [DONE]\n\n")
        }
        val client = HttpClient(
            MockEngine { _ ->
                respond(
                    content = sse,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString()),
                )
            },
        )
        val model = OpenAiChatModel(
            httpClient = client,
            binding = AgentModelBinding(
                connection = ProviderConnection(
                    id = "c1",
                    name = "OpenAI",
                    preset = ProviderPreset.OPENAI,
                    protocol = ProviderProtocol.OPENAI_CHAT,
                    baseUrl = "https://example.test/v1",
                    apiKey = "sk-test",
                    models = listOf(ProviderModel("o3-mini", enabled = true)),
                ),
                modelId = "o3-mini",
                effort = ThinkingEffort.MEDIUM,
                sessionId = "s1",
            ),
        )
        val responses = model.generateContent(
            request = LlmRequest(
                contents = listOf(Content(role = Role.USER, parts = listOf(Part(text = "hi")))),
            ),
            stream = true,
        ).toList()

        val finalResponse = responses.last()
        val parts = finalResponse.content?.parts.orEmpty()
        assertTrue(parts.any { it.thought == true && it.text == "Planning step" })
        assertTrue(parts.any { it.thought != true && it.text == "Hello world" })
        val call = parts.firstNotNullOfOrNull { it.functionCall }
        assertEquals("search_notes", call?.name)
        assertEquals("kmp", call?.args?.get("query"))
        client.close()
    }

    @Test
    fun anthropicMessagesModelStreamsThinkingAndText() = runTest {
        val sse = buildString {
            append("event: content_block_start\n")
            append("data: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"thinking\"}}\n\n")
            append("event: content_block_delta\n")
            append("data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"Deep check\"}}\n\n")
            append("event: content_block_start\n")
            append("data: {\"type\":\"content_block_start\",\"index\":1,\"content_block\":{\"type\":\"text\"}}\n\n")
            append("event: content_block_delta\n")
            append("data: {\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"text_delta\",\"text\":\"Final answer\"}}\n\n")
            append("event: message_delta\n")
            append("data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n")
        }
        val client = HttpClient(
            MockEngine { _ ->
                respond(
                    content = sse,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString()),
                )
            },
        )
        val model = AnthropicMessagesModel(
            httpClient = client,
            binding = AgentModelBinding(
                connection = ProviderConnection(
                    id = "c2",
                    name = "Anthropic",
                    preset = ProviderPreset.ANTHROPIC,
                    protocol = ProviderProtocol.ANTHROPIC_MESSAGES,
                    baseUrl = "https://api.anthropic.test",
                    apiKey = "ant-test",
                    models = listOf(ProviderModel("claude-3-7-sonnet-latest", enabled = true)),
                ),
                modelId = "claude-3-7-sonnet-latest",
                effort = ThinkingEffort.LOW,
                sessionId = "s2",
            ),
        )
        val responses = model.generateContent(
            request = LlmRequest(
                contents = listOf(Content(role = Role.USER, parts = listOf(Part(text = "hi")))),
            ),
            stream = true,
        ).toList()

        val finalParts = responses.last().content?.parts.orEmpty()
        assertTrue(finalParts.any { it.thought == true && it.text == "Deep check" })
        assertTrue(finalParts.any { it.thought != true && it.text == "Final answer" })
        client.close()
    }

    @Test
    fun geminiContentModelAndCatalogClientParseKotlinxJson() = runTest {
        val sse = buildString {
            append("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Gemini reply\"}]},\"finishReason\":\"STOP\"}]}\n\n")
        }
        val client = HttpClient(
            MockEngine { request ->
                if (request.url.encodedPath.endsWith("/models")) {
                    respond(
                        content = "{\"models\":[{\"name\":\"models/gemini-2.5-flash\",\"supportedGenerationMethods\":[\"generateContent\"]}]}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                } else {
                    respond(
                        content = sse,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString()),
                    )
                }
            },
        )
        val connection = ProviderConnection(
            id = "c3",
            name = "Gemini",
            preset = ProviderPreset.GEMINI,
            protocol = ProviderProtocol.GEMINI_CONTENT,
            baseUrl = "https://generativelanguage.test",
            apiKey = "gem-test",
            models = listOf(ProviderModel("gemini-2.5-flash", enabled = true)),
        )
        val catalog = ProviderCatalogClient(client)
        assertEquals(listOf("gemini-2.5-flash"), catalog.listModels(connection))

        val model = GeminiContentModel(
            httpClient = client,
            binding = AgentModelBinding(
                connection = connection,
                modelId = "gemini-2.5-flash",
                effort = ThinkingEffort.OFF,
                sessionId = "s3",
            ),
        )
        val responses = model.generateContent(
            request = LlmRequest(
                contents = listOf(Content(role = Role.USER, parts = listOf(Part(text = "hello")))),
            ),
            stream = true,
        ).toList()
        val text = responses.last().content?.parts.orEmpty().mapNotNull { it.text }.joinToString("")
        assertEquals("Gemini reply", text)
        client.close()
    }

    private class FakeMemoryMonitor(
        private val totalRam: Long,
    ) : SystemMemoryMonitor {
        private var listener: (() -> Unit)? = null

        override fun totalRamBytes(): Long = totalRam

        override fun isLowMemoryDevice(): Boolean = totalRam < SystemMemoryMonitor.LOW_MEMORY_BYTES

        override fun registerPressureListener(listener: () -> Unit): AutoCloseable {
            this.listener = listener
            return AutoCloseable { this.listener = null }
        }

        fun triggerLowMemory() {
            listener?.invoke()
        }
    }
}

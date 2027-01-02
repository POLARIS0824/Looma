package com.example.looma.feature.agent.data

import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.core.localmodel.DesktopEmbeddingRuntime
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.localmodel.SystemMemoryMonitor
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceConfig
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceRuntime
import com.example.looma.feature.agent.data.local.LocalInferenceChunk
import com.example.looma.feature.agent.data.local.LocalInferenceMessage
import com.example.looma.feature.agent.data.local.LocalInferenceRequest
import com.example.looma.feature.agent.data.local.LocalInferenceRole
import com.example.looma.feature.agent.data.local.LocalInferenceRuntime
import com.example.looma.feature.agent.data.local.LocalInferenceToolCall
import com.example.looma.feature.agent.data.memory.SqliteMemoryService
import com.example.looma.feature.agent.data.provider.AgentModelFactory
import com.example.looma.feature.agent.data.session.AgentSessionDatabase
import com.example.looma.feature.agent.data.session.KmpRoomSessionService
import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.api.NoteSearchOutcome
import com.google.adk.kt.events.Event
import com.google.adk.kt.events.EventActions
import com.google.adk.kt.memory.MemoryEntry
import com.google.adk.kt.sessions.GetSessionConfig
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalTime::class)
class DesktopAiRuntimeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun kmpRoomSessionServicePersistsStateEventsAndFilters() = runTest {
        val appPaths = AppPaths(baseDir = tempFolder.newFolder("room-sessions"))
        val db = AgentSessionDatabase.build(appPaths)
        val service = KmpRoomSessionService(db)
        try {
            val key = SessionKey(appName = "looma", userId = "vault-1", id = "sess-1")
            val created = service.createSession(key, mapOf("topic" to "kmp", "temp:ephemeral" to "skip"))
            assertEquals("kmp", created.state["topic"])
            assertNull(created.state["temp:ephemeral"])

            service.appendEvent(
                created,
                Event(
                    id = "e1",
                    author = "user",
                    timestamp = 1_000L,
                    content = Content(role = Role.USER, parts = listOf(Part(text = "First turn"))),
                    actions = EventActions(stateDelta = mutableMapOf("step" to "1", "temp:t" to "x")),
                ),
            )
            service.appendEvent(
                created,
                Event(
                    id = "e-partial",
                    author = "agent",
                    partial = true,
                    timestamp = 1_500L,
                    content = Content(role = Role.MODEL, parts = listOf(Part(text = "Partial"))),
                ),
            )
            service.appendEvent(
                created,
                Event(
                    id = "e2",
                    author = "agent",
                    timestamp = 2_000L,
                    content = Content(role = Role.MODEL, parts = listOf(Part(text = "Second turn"))),
                ),
            )

            val loaded = service.getSession(key, null)
            assertNotNull(loaded)
            assertEquals(2, loaded!!.events.size)
            assertEquals("1", loaded.state["step"])
            assertNull(loaded.state["temp:t"])

            val recent = service.getSession(key, GetSessionConfig(numRecentEvents = 1))
            assertEquals(listOf("e2"), recent!!.events.map { it.id })

            val after = service.getSession(
                key,
                GetSessionConfig(afterTimestamp = Instant.fromEpochMilliseconds(1_500L)),
            )
            assertEquals(listOf("e2"), after!!.events.map { it.id })

            assertEquals(1, service.listSessions("looma", "vault-1").sessions.size)
            assertEquals(2, service.listEvents(key).events.size)

            service.deleteSession(key)
            assertNull(service.getSession(key, null))
            assertTrue(service.listEvents(key).events.isEmpty())
        } finally {
            service.close()
        }
    }

    @Test
    fun desktopEmbeddingRuntimeNormalizesVectorsAndSupportsDelegate() = runTest {
        val client = HttpClient(
            MockEngine { _ ->
                respond(
                    content = "{\"data\":[{\"embedding\":[3.0,4.0]}]}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        val runtime = DesktopEmbeddingRuntime(
            httpClient = client,
            configProvider = {
                DesktopEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "embeddinggemma",
                    dimensions = 2,
                )
            },
        )
        assertTrue(runtime.isReady)
        assertEquals("desktop-openai-compatible", runtime.backend)
        val vec = runtime.query("hello")
        assertEquals(2, vec.size)
        assertTrue(abs(vec[0] - 0.6f) < 1e-4f)
        assertTrue(abs(vec[1] - 0.8f) < 1e-4f)
        client.close()

        val delegateRuntime = DesktopEmbeddingRuntime(
            delegate = object : EmbeddingRuntime {
                override val isReady: Boolean = true
                override val backend: String = "onnx-directml"
                override val dimensions: Int = 2
                override suspend fun document(text: String, title: String): FloatArray = floatArrayOf(0f, 1f)
                override suspend fun query(text: String): FloatArray = floatArrayOf(1f, 0f)
                override fun close() = Unit
            },
        )
        assertEquals("onnx-directml", delegateRuntime.backend)
        assertEquals(1f, delegateRuntime.query("q")[0], 1e-5f)
    }

    @Test
    fun desktopLocalInferenceRuntimeStreamsReasoningThinkTagsAndToolCalls() = runTest {
        val session = LocalModelSession(StaticMemoryMonitor())
        val sse = buildString {
            append("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"Check vault\"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"content\":\"<think>inline thought</think>Answer text\"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"name\":\"list_notes\",\"arguments\":\"{\\\"limit\\\":5}\"}}]}}]}\n\n")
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
        val runtime = DesktopLocalInferenceRuntime(
            session = session,
            httpClient = client,
            configProvider = {
                DesktopLocalInferenceConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    thinkingModels = setOf("*"),
                )
            },
        )
        assertTrue(runtime.supportsThinking("gemma-3"))
        val chunks = runtime.stream(
            LocalInferenceRequest(
                modelId = "gemma-3",
                systemInstruction = "Be concise",
                history = emptyList(),
                lastMessage = LocalInferenceMessage(LocalInferenceRole.USER, "List notes"),
                effort = ThinkingEffort.MEDIUM,
                toolDescriptions = emptyList(),
            ),
        ).toList()

        val thoughts = chunks.joinToString("") { it.thought }
        val text = chunks.joinToString("") { it.text }
        val toolCalls = chunks.flatMap { it.toolCalls }
        assertTrue(thoughts.contains("Check vault"))
        assertTrue(thoughts.contains("inline thought"))
        assertEquals("Answer text", text)
        assertEquals(1, toolCalls.size)
        assertEquals("list_notes", toolCalls.single().name)
        client.close()

        val delegated = DesktopLocalInferenceRuntime(
            session = session,
            delegate = object : LocalInferenceRuntime {
                override suspend fun <T> withGenerationLease(block: suspend () -> T): T = block()
                override fun supportsThinking(modelId: String): Boolean = true
                override fun cancelActive() = Unit
                override suspend fun resetConversation() = Unit
                override fun stream(request: LocalInferenceRequest): Flow<LocalInferenceChunk> =
                    flowOf(LocalInferenceChunk(text = "from-native-delegate"))
            },
        )
        val delegateChunks = delegated.stream(
            LocalInferenceRequest(
                modelId = "native",
                systemInstruction = null,
                history = emptyList(),
                lastMessage = LocalInferenceMessage(LocalInferenceRole.USER, "hi"),
                effort = ThinkingEffort.OFF,
                toolDescriptions = emptyList(),
            ),
        ).toList()
        assertEquals("from-native-delegate", delegateChunks.single().text)
    }

    @Test
    fun desktopLocalInferenceRuntimeCorrelatesMultiTurnToolCallIdsAndFallback() = runTest {
        val session = LocalModelSession(StaticMemoryMonitor())
        var capturedBody: String? = null
        val client = HttpClient(
            MockEngine { request ->
                capturedBody = (request.body as TextContent).text
                respond(
                    content = "data: {\"choices\":[{\"delta\":{\"content\":\"done\"}}]}\n\ndata: [DONE]\n\n",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString()),
                )
            },
        )
        val runtime = DesktopLocalInferenceRuntime(
            session = session,
            httpClient = client,
            configProvider = {
                DesktopLocalInferenceConfig(baseUrl = "http://127.0.0.1:11434/v1")
            },
        )
        try {
            runtime.stream(
                LocalInferenceRequest(
                    modelId = "gemma-local",
                    systemInstruction = null,
                    history = listOf(
                        LocalInferenceMessage(LocalInferenceRole.USER, "Find notes"),
                        LocalInferenceMessage(
                            role = LocalInferenceRole.MODEL,
                            text = "",
                            toolCalls = listOf(
                                LocalInferenceToolCall("search_notes", mapOf("query" to "alpha")),
                                LocalInferenceToolCall("read_note", mapOf("path" to "a.md")),
                            ),
                        ),
                        LocalInferenceMessage(
                            role = LocalInferenceRole.TOOL,
                            text = "",
                            toolResponses = listOf(
                                "search_notes" to "{\"hits\":1}",
                                "read_note" to "{\"text\":\"alpha\"}",
                            ),
                        ),
                        LocalInferenceMessage(
                            role = LocalInferenceRole.MODEL,
                            text = "",
                            toolCalls = listOf(
                                LocalInferenceToolCall("semantic_search", mapOf("query" to "beta")),
                            ),
                        ),
                        LocalInferenceMessage(
                            role = LocalInferenceRole.TOOL,
                            text = "",
                            toolResponses = listOf(
                                "semantic_search" to "{\"hits\":2}",
                                "extra_tool" to "{\"ok\":true}",
                            ),
                        ),
                    ),
                    lastMessage = LocalInferenceMessage(LocalInferenceRole.USER, "Summarize"),
                    effort = ThinkingEffort.OFF,
                    toolDescriptions = emptyList(),
                ),
            ).toList()

            val payload = Json.parseToJsonElement(requireNotNull(capturedBody)).jsonObject
            val messages = payload.getValue("messages").jsonArray
            val assistantCallIds = messages
                .filter { it.jsonObject["role"]?.jsonPrimitive?.content == "assistant" }
                .flatMap { msg ->
                    msg.jsonObject["tool_calls"]?.jsonArray.orEmpty().map {
                        it.jsonObject.getValue("id").jsonPrimitive.content
                    }
                }
            val toolResponseCallIds = messages
                .filter { it.jsonObject["role"]?.jsonPrimitive?.content == "tool" }
                .map { it.jsonObject.getValue("tool_call_id").jsonPrimitive.content }

            assertEquals(listOf("local_call_0", "local_call_1", "local_call_2"), assistantCallIds)
            assertEquals(listOf("local_call_0", "local_call_1", "local_call_2", "local_call_3"), toolResponseCallIds)
        } finally {
            client.close()
        }
    }

    @Test
    fun desktopLocalInferenceRuntimeAppliesThinkingCheckToModelIdOverride() = runTest {
        val session = LocalModelSession(StaticMemoryMonitor())
        val capturedBodies = mutableListOf<String>()
        val client = HttpClient(
            MockEngine { request ->
                capturedBodies += (request.body as TextContent).text
                respond(
                    content = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString()),
                )
            },
        )
        var currentConfig = DesktopLocalInferenceConfig(
            baseUrl = "http://127.0.0.1:11434/v1",
            modelIdOverride = "deepseek-r1",
            thinkingModels = setOf("deepseek-r1"),
        )
        val runtime = DesktopLocalInferenceRuntime(
            session = session,
            httpClient = client,
            configProvider = { currentConfig },
        )
        try {
            runtime.stream(
                LocalInferenceRequest(
                    modelId = "gemma-local",
                    systemInstruction = null,
                    history = emptyList(),
                    lastMessage = LocalInferenceMessage(LocalInferenceRole.USER, "Reason carefully"),
                    effort = ThinkingEffort.HIGH,
                    toolDescriptions = emptyList(),
                ),
            ).toList()

            currentConfig = DesktopLocalInferenceConfig(
                baseUrl = "http://127.0.0.1:11434/v1",
                modelIdOverride = "llama-plain",
                thinkingModels = setOf("gemma-local"),
            )
            runtime.stream(
                LocalInferenceRequest(
                    modelId = "gemma-local",
                    systemInstruction = null,
                    history = emptyList(),
                    lastMessage = LocalInferenceMessage(LocalInferenceRole.USER, "Plain answer"),
                    effort = ThinkingEffort.HIGH,
                    toolDescriptions = emptyList(),
                ),
            ).toList()

            val firstPayload = Json.parseToJsonElement(capturedBodies[0]).jsonObject
            assertEquals("deepseek-r1", firstPayload.getValue("model").jsonPrimitive.content)
            assertEquals("high", firstPayload["reasoning_effort"]?.jsonPrimitive?.content)
            assertNull(firstPayload["temperature"])

            val secondPayload = Json.parseToJsonElement(capturedBodies[1]).jsonObject
            assertEquals("llama-plain", secondPayload.getValue("model").jsonPrimitive.content)
            assertNull(secondPayload["reasoning_effort"])
            assertEquals("0.0", secondPayload["temperature"]?.jsonPrimitive?.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun adkAgentRuntimeRunsEndToEndOnDesktopWithKmpRoomSessionAndSqliteMemory() = runTest {
        val appPaths = AppPaths(baseDir = tempFolder.newFolder("desktop-e2e"))
        val vaultDir = tempFolder.newFolder("desktop-vault")
        val vault = Vault(id = VaultId("desktop-vault-1"), rootPath = vaultDir.absolutePath)
        val vaultProvider = FakeVaultProvider(vault)
        val indexScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val indexDb = IndexDatabase.build(appPaths)
        val noteFiles = NoteFiles()
        val indexStore = IndexStore(indexDb, noteFiles)
        val noteStore = NoteStore(vaults = vaultProvider, index = indexStore)
        val noteIndex = NoteIndex(
            store = indexStore,
            files = noteFiles,
            vaults = vaultProvider,
            notes = noteStore,
            scope = indexScope,
        )
        val session = LocalModelSession(StaticMemoryMonitor())

        val localClient = HttpClient(
            MockEngine { _ ->
                val sse = buildString {
                    append("data: {\"choices\":[{\"delta\":{\"content\":\"Desktop KMP agent ready!\"}}]}\n\n")
                    append("data: [DONE]\n\n")
                }
                respond(
                    content = sse,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString()),
                )
            },
        )
        val localRuntime = DesktopLocalInferenceRuntime(
            session = session,
            httpClient = localClient,
            configProvider = {
                DesktopLocalInferenceConfig(baseUrl = "http://127.0.0.1:11434/v1")
            },
        )
        val sessionDb = AgentSessionDatabase.build(appPaths)
        val sessionService = KmpRoomSessionService(sessionDb)
        val memoryService = SqliteMemoryService(
            databasePath = appPaths.databasePath("looma_agent_memory.db"),
        )
        val runtime = AdkAgentRuntime(
            notes = noteStore,
            noteIndex = noteIndex,
            vaults = vaultProvider,
            search = FakeNoteSearch(),
            models = AgentModelFactory(httpClient = localClient, localRuntime = localRuntime),
            localRuntime = localRuntime,
            builtInSkills = ClasspathSkillSource(),
            disabledSkills = { emptySet() },
            sessionService = sessionService,
            memoryService = memoryService,
        )
        try {
            val updates = mutableListOf<AgentRunUpdate>()
            val sessionId = runtime.run(
                prompt = "Remember that our release codename is Aurora.",
                connection = null,
                modelId = "gemma-local",
                effort = ThinkingEffort.OFF,
                onUpdate = { updates += it },
            )
            assertTrue(sessionId.isNotBlank())
            assertTrue(updates.any { it is AgentRunUpdate.Text && it.text.contains("Desktop KMP agent ready!") })

            val sessions = runtime.listSessions(vault.id)
            assertEquals(1, sessions.size)
            assertEquals(sessionId, sessions.single().sessionId)
            val messages = runtime.loadSession(vault.id, sessionId)
            assertTrue(messages.size >= 2)

            val recalled = memoryService.searchMemory(
                appName = "looma_agent",
                userId = vault.id.value,
                query = "Desktop KMP agent",
            ).memories
            assertTrue(recalled.isNotEmpty())

            val skills = runtime.listSkills(vault)
            assertEquals(3, skills.size)
        } finally {
            runtime.close()
            localClient.close()
            indexScope.cancel()
            indexDb.close()
        }
    }

    @Test
    fun sqliteMemoryServiceEmbedsDuringActiveGenerationLeaseWithoutLocalModelBusyException() = runBlocking {
        val appPaths = AppPaths(baseDir = tempFolder.newFolder("memory-lease-test"))
        val session = LocalModelSession(StaticMemoryMonitor(lowMemory = true))
        val requestCount = AtomicInteger(0)
        val client = HttpClient(
            MockEngine { _ ->
                requestCount.incrementAndGet()
                respond(
                    content = "{\"data\":[{\"embedding\":[1.0,0.0]}]}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        val embeddingRuntime = DesktopEmbeddingRuntime(
            httpClient = client,
            configProvider = {
                DesktopEmbeddingConfig(
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "embeddinggemma",
                    dimensions = 2,
                )
            },
        )
        val memoryService = SqliteMemoryService(
            databasePath = appPaths.databasePath(SqliteMemoryService.DATABASE_NAME),
            embeddingRuntime = embeddingRuntime,
        )
        try {
            withTimeout(5_000) {
                session.leaseGeneration {
                    memoryService.addMemory(
                        appName = "looma_agent",
                        userId = "vault-1",
                        memories = listOf(
                            MemoryEntry(
                                id = "m1",
                                author = "user",
                                content = Content(role = Role.USER, parts = listOf(Part(text = "Aurora release codename"))),
                            ),
                        ),
                    )
                    val recalled = memoryService.searchMemory(
                        appName = "looma_agent",
                        userId = "vault-1",
                        query = "unrelated vector probe",
                    ).memories
                    assertEquals(2, requestCount.get())
                    assertEquals(1, recalled.size)
                    assertTrue(recalled.single().content.parts.first().text.orEmpty().contains("Aurora"))
                }
            }
        } finally {
            memoryService.close()
            client.close()
        }
    }

    @Test
    fun desktopRuntimesAllowLoopbackHttpAndRemoteHttpsEndpoints() = runTest {
        val allowedUrls = listOf(
            "http://127.0.0.1:11434/v1",
            "http://localhost:11434/v1",
            "http://LOCALHOST:11434/v1",
            "http://[::1]:11434/v1",
            "https://example.com/v1",
        )
        val session = LocalModelSession(StaticMemoryMonitor())
        val client = HttpClient(
            MockEngine { request ->
                if (request.url.encodedPath.endsWith("/chat/completions")) {
                    respond(
                        content = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString()),
                    )
                } else {
                    respond(
                        content = """{"data":[{"embedding":[1.0,0.0,0.0,0.0]}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            },
        )
        val request = LocalInferenceRequest(
            modelId = "gemma-local",
            systemInstruction = null,
            history = emptyList(),
            lastMessage = LocalInferenceMessage(LocalInferenceRole.USER, "hi"),
            effort = ThinkingEffort.OFF,
            toolDescriptions = emptyList(),
        )
        try {
            for (url in allowedUrls) {
                val infRuntime = DesktopLocalInferenceRuntime(
                    session = session,
                    httpClient = client,
                    configProvider = { DesktopLocalInferenceConfig(baseUrl = url, apiKey = "sk-test-inert") },
                )
                val chunks = infRuntime.stream(request).toList()
                assertEquals("ok", chunks.joinToString("") { it.text })

                val embRuntime = DesktopEmbeddingRuntime(
                    httpClient = client,
                    configProvider = {
                        DesktopEmbeddingConfig(
                            baseUrl = url,
                            modelId = "test-embed",
                            apiKey = "sk-test-inert",
                            dimensions = 4,
                        )
                    },
                )
                assertTrue("Expected embedding runtime ready for $url", embRuntime.isReady)
                val vector = embRuntime.document("hello", "Note")
                assertEquals(4, vector.size)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun desktopRuntimesRejectRemoteHttpAndMalformedUrlsWithoutSendingRequests() = runTest {
        val rejectedUrls = listOf(
            "http://198.51.100.10:8080/v1",
            "http://user:pass@localhost:11434/v1",
            "https://example.com/v1?x=1",
            "https://example.com/v1#frag",
            "ftp://localhost:11434/v1",
            "file:///etc/passwd",
        )
        val session = LocalModelSession(StaticMemoryMonitor())
        val requestCount = AtomicInteger(0)
        val client = HttpClient(
            MockEngine { _ ->
                requestCount.incrementAndGet()
                respond(
                    content = """{"data":[{"embedding":[1.0,0.0,0.0,0.0]}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        val request = LocalInferenceRequest(
            modelId = "gemma-local",
            systemInstruction = null,
            history = emptyList(),
            lastMessage = LocalInferenceMessage(LocalInferenceRole.USER, "CANARY_NOTE_PLAINTEXT_MARKER"),
            effort = ThinkingEffort.OFF,
            toolDescriptions = emptyList(),
        )
        try {
            for (url in rejectedUrls) {
                val infRuntime = DesktopLocalInferenceRuntime(
                    session = session,
                    httpClient = client,
                    configProvider = { DesktopLocalInferenceConfig(baseUrl = url, apiKey = "sk-test-inert-inf") },
                )
                try {
                    infRuntime.stream(request).toList()
                    fail("Expected DesktopLocalInferenceRuntime.stream to reject $url")
                } catch (error: ModelRequestException) {
                    assertEquals(AgentFailure.INVALID_CONFIGURATION, error.failure)
                }

                val embRuntime = DesktopEmbeddingRuntime(
                    httpClient = client,
                    configProvider = {
                        DesktopEmbeddingConfig(
                            baseUrl = url,
                            modelId = "test-embed",
                            apiKey = "sk-test-inert-emb",
                            dimensions = 4,
                        )
                    },
                )
                assertFalse("Expected embedding runtime not ready for $url", embRuntime.isReady)
                try {
                    embRuntime.document("CANARY_NOTE_PLAINTEXT_MARKER", "Private Note")
                    fail("Expected DesktopEmbeddingRuntime.document to reject $url")
                } catch (_: IllegalArgumentException) {
                }
            }
            assertEquals(0, requestCount.get())
        } finally {
            client.close()
        }
    }

    private class StaticMemoryMonitor(private val lowMemory: Boolean = false) : SystemMemoryMonitor {
        override fun totalRamBytes(): Long = if (lowMemory) 4L * 1024 * 1024 * 1024 else 16L * 1024 * 1024 * 1024
        override fun isLowMemoryDevice(): Boolean = lowMemory
        override fun registerPressureListener(listener: () -> Unit): AutoCloseable = AutoCloseable {}
    }

    private class FakeVaultProvider(private val vault: Vault) : VaultProvider {
        override suspend fun requireCurrentVault(): Vault = vault
    }

    private class FakeNoteSearch : NoteSearch {
        override suspend fun keyword(query: String, limit: Int): NoteSearchOutcome =
            NoteSearchOutcome.Found(emptyList())

        override suspend fun semantic(query: String, limit: Int): NoteSearchOutcome =
            NoteSearchOutcome.Found(emptyList())
    }
}

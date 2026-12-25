package com.example.looma.feature.agent.data

import android.app.Application
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.data.local.LocalModelEngineManager
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.data.provider.AgentModelFactory
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingCapabilities
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.api.NoteSearchOutcome
import com.google.adk.kt.memory.InMemoryMemoryService
import com.google.adk.kt.sessions.InMemorySessionService
import io.ktor.client.HttpClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AgentSessionResetRegressionTest {
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var vaults: VaultRepository
    private lateinit var server: FakeAnthropicServer
    private lateinit var client: HttpClient
    private lateinit var runtime: AdkAgentRuntime

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        db = Room.inMemoryDatabaseBuilder(app, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-agent-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        vaults = VaultRepository(app, VaultStorageAccess(app), scope)
        runBlocking {
            assertNull(vaults.connect(vaultDir))
        }
        val files = NoteFiles()
        val indexStore = IndexStore(db, files)
        val noteStore = NoteStore(vaults, indexStore)
        val noteIndex = NoteIndex(indexStore, files, vaults, noteStore, scope)
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val localRepo = LocalModelRepository(app, scope)
        val localEngine = LocalModelEngineManager(app, LocalModelSession { false }, localRepo)
        server = FakeAnthropicServer()
        client = createLoomaHttpClient()
        runtime = AdkAgentRuntime(
            notes = noteStore,
            noteIndex = noteIndex,
            vaults = vaults,
            search = EmptyNoteSearch(),
            models = AgentModelFactory(client, localEngine),
            localRuntime = localEngine,
            builtInSkills = ClasspathSkillSource(),
            disabledSkills = { emptySet() },
            sessionService = InMemorySessionService(),
            memoryService = InMemoryMemoryService(),
        )
    }

    @After
    fun tearDown() {
        if (::runtime.isInitialized) runtime.close()
        if (::client.isInitialized) client.close()
        if (::server.isInitialized) server.close()
        if (::scope.isInitialized) scope.cancel()
        if (::db.isInitialized) db.close()
        if (::vaultDir.isInitialized) vaultDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun enablingAnthropicThinkingMidConversationStartsFreshSession() = runBlocking {
        withTimeout(15_000) {
            val connection = connection()
            assertTrue(ThinkingCapabilities.supportsThinking(ProviderProtocol.ANTHROPIC_MESSAGES, SONNET_MODEL))
            val firstUpdates = mutableListOf<AgentRunUpdate>()
            val secondUpdates = mutableListOf<AgentRunUpdate>()

            runtime.run("first", connection, SONNET_MODEL, ThinkingEffort.OFF) { firstUpdates += it }
            runtime.run("second", connection, SONNET_MODEL, ThinkingEffort.LOW) { secondUpdates += it }

            assertEquals(listOf("/v1/messages", "/v1/messages"), server.paths.toList())
            assertEquals(listOf(200, 200), server.statuses.toList())
            assertEquals(2, server.bodies.size)

            val first = server.bodies[0]
            val second = server.bodies[1]
            assertEquals(SONNET_MODEL, first.getString("model"))
            assertEquals(SONNET_MODEL, second.getString("model"))
            assertEquals("disabled", first.getJSONObject("thinking").getString("type"))
            assertEquals("enabled", second.getJSONObject("thinking").getString("type"))

            val firstMessages = first.getJSONArray("messages")
            assertEquals(1, firstMessages.length())
            assertEquals("user", firstMessages.getJSONObject(0).getString("role"))
            assertEquals("first", firstMessages.userText(0))

            val secondMessages = second.getJSONArray("messages")
            assertEquals(1, secondMessages.length())
            assertEquals("user", secondMessages.getJSONObject(0).getString("role"))
            assertEquals("second", secondMessages.userText(0))

            assertEquals("pong", firstUpdates.text())
            assertEquals("pong", secondUpdates.text())
            assertTrue(secondUpdates.any { it is AgentRunUpdate.Thinking && it.text.isNotEmpty() })
        }
    }

    @Test
    fun switchingAnthropicModelMidConversationStartsFreshSession() = runBlocking {
        withTimeout(15_000) {
            val connection = connection()
            assertTrue(ThinkingCapabilities.supportsThinking(ProviderProtocol.ANTHROPIC_MESSAGES, SONNET_MODEL))
            assertTrue(ThinkingCapabilities.supportsThinking(ProviderProtocol.ANTHROPIC_MESSAGES, OPUS_MODEL))
            val firstUpdates = mutableListOf<AgentRunUpdate>()
            val secondUpdates = mutableListOf<AgentRunUpdate>()

            runtime.run("first", connection, SONNET_MODEL, ThinkingEffort.OFF) { firstUpdates += it }
            runtime.run("second", connection, OPUS_MODEL, ThinkingEffort.OFF) { secondUpdates += it }

            assertEquals(listOf(200, 200), server.statuses.toList())
            assertEquals(2, server.bodies.size)

            val first = server.bodies[0]
            val second = server.bodies[1]
            assertEquals(SONNET_MODEL, first.getString("model"))
            assertEquals(OPUS_MODEL, second.getString("model"))
            assertEquals("disabled", second.getJSONObject("thinking").getString("type"))

            val firstMessages = first.getJSONArray("messages")
            assertEquals(1, firstMessages.length())
            assertEquals("first", firstMessages.userText(0))

            val secondMessages = second.getJSONArray("messages")
            assertEquals(1, secondMessages.length())
            assertEquals("user", secondMessages.getJSONObject(0).getString("role"))
            assertEquals("second", secondMessages.userText(0))

            assertEquals("pong", firstUpdates.text())
            assertEquals("pong", secondUpdates.text())
        }
    }

    @Test
    fun unchangedAnthropicThinkingSettingsKeepConversationHistory() = runBlocking {
        withTimeout(15_000) {
            val connection = connection()
            val firstUpdates = mutableListOf<AgentRunUpdate>()
            val secondUpdates = mutableListOf<AgentRunUpdate>()

            runtime.run("first", connection, SONNET_MODEL, ThinkingEffort.LOW) { firstUpdates += it }
            runtime.run("second", connection, SONNET_MODEL, ThinkingEffort.LOW) { secondUpdates += it }

            assertEquals(listOf(200, 200), server.statuses.toList())
            assertEquals(2, server.bodies.size)

            val second = server.bodies[1]
            assertEquals(SONNET_MODEL, second.getString("model"))
            assertEquals("enabled", second.getJSONObject("thinking").getString("type"))

            val messages = second.getJSONArray("messages")
            assertEquals(3, messages.length())
            assertEquals("user", messages.getJSONObject(0).getString("role"))
            assertEquals("first", messages.userText(0))
            assertEquals("assistant", messages.getJSONObject(1).getString("role"))
            assertEquals("thinking", messages.getJSONObject(1).getJSONArray("content").getJSONObject(0).getString("type"))
            assertEquals("user", messages.getJSONObject(2).getString("role"))
            assertEquals("second", messages.userText(2))

            assertEquals("pong", firstUpdates.text())
            assertEquals("pong", secondUpdates.text())
        }
    }

    private fun connection(): ProviderConnection = ProviderConnection(
        id = "test-anthropic",
        name = "Test Anthropic",
        preset = ProviderPreset.ANTHROPIC,
        protocol = ProviderProtocol.ANTHROPIC_MESSAGES,
        baseUrl = server.baseUrl,
        apiKey = "test-key",
    )

    private fun List<AgentRunUpdate>.text(): String =
        filterIsInstance<AgentRunUpdate.Text>().joinToString("") { it.text }

    private companion object {
        const val SONNET_MODEL = "claude-sonnet-4-20250514"
        const val OPUS_MODEL = "claude-opus-4-1-20250805"
    }
}

private class EmptyNoteSearch : NoteSearch {
    override suspend fun keyword(query: String, limit: Int): NoteSearchOutcome =
        NoteSearchOutcome.Found(emptyList())

    override suspend fun semantic(query: String, limit: Int): NoteSearchOutcome =
        NoteSearchOutcome.Found(emptyList())
}

private fun JSONArray.userText(index: Int): String {
    val content = getJSONObject(index).getJSONArray("content")
    return (0 until content.length())
        .mapNotNull { content.optJSONObject(it) }
        .filter { it.optString("type") == "text" }
        .joinToString("") { it.optString("text") }
}

private class FakeAnthropicServer : AutoCloseable {
    private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    private val closed = AtomicBoolean(false)
    val baseUrl: String = "http://localhost:${socket.localPort}"
    val paths = CopyOnWriteArrayList<String>()
    val statuses = CopyOnWriteArrayList<Int>()
    val bodies = CopyOnWriteArrayList<JSONObject>()

    private val worker = Thread {
        while (!closed.get()) {
            val connection = try {
                socket.accept()
            } catch (_: IOException) {
                break
            }
            connection.use { client ->
                try {
                    handle(client)
                } catch (_: IOException) {
                }
            }
        }
    }.apply {
        isDaemon = true
        start()
    }

    private fun handle(connection: Socket) {
        val request = readRequest(connection.getInputStream()) ?: return
        val body = runCatching { JSONObject(request.body) }.getOrElse { JSONObject() }
        val thinkingEnabled = body.optJSONObject("thinking")?.optString("type") == "enabled"
        val invalidHistory = thinkingEnabled && invalidThinkingHistory(body.optJSONArray("messages"))
        bodies += body
        paths += request.path
        val status: Int
        val contentType: String
        val responseBody: String
        if (invalidHistory) {
            status = 400
            contentType = "application/json"
            responseBody = JSONObject()
                .put("type", "error")
                .put(
                    "error",
                    JSONObject()
                        .put("type", "invalid_request_error")
                        .put(
                            "message",
                            "messages.1.content.0: Expected `thinking` or `redacted_thinking`, but found `text`",
                        ),
                )
                .toString()
        } else {
            status = 200
            contentType = "text/event-stream"
            responseBody = sseResponse(thinkingEnabled)
        }
        statuses += status
        val payload = responseBody.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 $status ${if (status == 200) "OK" else "Bad Request"}\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${payload.size}\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(Charsets.UTF_8)
        val output = connection.getOutputStream()
        output.write(head)
        output.write(payload)
        output.flush()
    }

    private fun sseResponse(thinkingEnabled: Boolean): String = buildString {
        fun frame(event: String, data: JSONObject) {
            append("event: ").append(event).append('\n')
            append("data: ").append(data).append('\n')
            append('\n')
        }
        val textIndex = if (thinkingEnabled) 1 else 0
        if (thinkingEnabled) {
            frame(
                "content_block_start",
                JSONObject()
                    .put("type", "content_block_start")
                    .put("index", 0)
                    .put(
                        "content_block",
                        JSONObject().put("type", "thinking").put("thinking", "").put("signature", ""),
                    ),
            )
            frame(
                "content_block_delta",
                JSONObject()
                    .put("type", "content_block_delta")
                    .put("index", 0)
                    .put("delta", JSONObject().put("type", "thinking_delta").put("thinking", THINKING_TEXT)),
            )
            frame(
                "content_block_delta",
                JSONObject()
                    .put("type", "content_block_delta")
                    .put("index", 0)
                    .put("delta", JSONObject().put("type", "signature_delta").put("signature", "sig-test")),
            )
            frame(
                "content_block_stop",
                JSONObject().put("type", "content_block_stop").put("index", 0),
            )
        }
        frame(
            "content_block_start",
            JSONObject()
                .put("type", "content_block_start")
                .put("index", textIndex)
                .put("content_block", JSONObject().put("type", "text").put("text", "")),
        )
        frame(
            "content_block_delta",
            JSONObject()
                .put("type", "content_block_delta")
                .put("index", textIndex)
                .put("delta", JSONObject().put("type", "text_delta").put("text", RESPONSE_TEXT)),
        )
        frame(
            "content_block_stop",
            JSONObject().put("type", "content_block_stop").put("index", textIndex),
        )
        frame(
            "message_delta",
            JSONObject()
                .put("type", "message_delta")
                .put("delta", JSONObject().put("stop_reason", "end_turn").put("stop_sequence", JSONObject.NULL))
                .put("usage", JSONObject().put("output_tokens", 1)),
        )
        frame(
            "message_stop",
            JSONObject().put("type", "message_stop"),
        )
    }

    private fun invalidThinkingHistory(messages: JSONArray?): Boolean {
        if (messages == null) return false
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index) ?: continue
            if (message.optString("role") != "assistant") continue
            val content = message.optJSONArray("content") ?: continue
            if (content.length() == 0) continue
            val firstType = content.optJSONObject(0)?.optString("type").orEmpty()
            if (firstType != "thinking" && firstType != "redacted_thinking") return true
        }
        return false
    }

    private fun readRequest(input: InputStream): RawRequest? {
        val header = ByteArrayOutputStream()
        var matched = 0
        while (true) {
            val b = input.read()
            if (b == -1) return null
            header.write(b)
            matched = when {
                b == '\r'.code -> if (matched == 0 || matched == 2) matched + 1 else 1
                b == '\n'.code -> if (matched == 1 || matched == 3) matched + 1 else 0
                else -> 0
            }
            if (matched == 4) break
        }
        val lines = String(header.toByteArray(), Charsets.UTF_8).split("\r\n")
        val requestLine = lines.firstOrNull().orEmpty()
        val path = requestLine.split(' ').getOrNull(1).orEmpty()
        val headers = lines.drop(1).filter { it.contains(':') }.associate { line ->
            val separator = line.indexOf(':')
            line.substring(0, separator).trim().lowercase() to line.substring(separator + 1).trim()
        }
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        val bodyBytes = when {
            contentLength > 0 -> {
                val bytes = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val count = input.read(bytes, read, contentLength - read)
                    if (count <= 0) break
                    read += count
                }
                bytes.copyOf(read)
            }
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> readChunked(input)
            else -> ByteArray(0)
        }
        return RawRequest(path, String(bodyBytes, Charsets.UTF_8))
    }

    private fun readChunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        fun readLine(): String {
            val line = StringBuilder()
            while (true) {
                val b = input.read()
                if (b == -1) break
                if (b == '\n'.code) break
                if (b != '\r'.code) line.append(b.toChar())
            }
            return line.toString()
        }
        while (true) {
            val size = readLine().substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size == 0) {
                readLine()
                break
            }
            val chunk = ByteArray(size)
            var read = 0
            while (read < size) {
                val count = input.read(chunk, read, size - read)
                if (count <= 0) break
                read += count
            }
            out.write(chunk, 0, read)
            readLine()
        }
        return out.toByteArray()
    }

    override fun close() {
        closed.set(true)
        runCatching { socket.close() }
        runCatching { worker.join(2_000) }
    }

    private data class RawRequest(val path: String, val body: String)

    private companion object {
        const val THINKING_TEXT = "thinking..."
        const val RESPONSE_TEXT = "pong"
    }
}

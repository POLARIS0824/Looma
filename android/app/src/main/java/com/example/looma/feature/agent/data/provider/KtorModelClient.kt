package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.LlmEvent
import com.example.looma.feature.agent.domain.LlmFinishReason
import com.example.looma.feature.agent.domain.LlmMessage
import com.example.looma.feature.agent.domain.LlmReasoningBlock
import com.example.looma.feature.agent.domain.LlmToolCall
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.agent.domain.ToolSpec
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

internal class KtorModelClient(
    private val httpClient: HttpClient,
) {
    suspend fun listModels(connection: ProviderConnection): List<String> = withContext(Dispatchers.IO) {
        val protocol = connection.protocol.protocol()
        val request = protocol.buildListModelsRequest(connection)
        val response = try {
            httpClient.get(request.url) {
                val headers = requestHeaders(connection, request, sessionId = null)
                headers.forEach { (name, value) -> header(name, value) }
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            throw ModelRequestException(mapThrowable(error), error)
        }
        val code = response.status.value
        val body = response.bodyAsText()
        if (code !in 200..299) {
            throw ModelRequestException(mapHttpStatus(code))
        }
        try {
            protocol.parseModelIds(body)
        } catch (_: Exception) {
            throw ModelRequestException(AgentFailure.PROVIDER_ERROR)
        }
    }

    fun stream(
        connection: ProviderConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String? = null,
        tools: List<ToolSpec> = emptyList(),
        maxOutputTokens: Int? = null,
        thinkingEffort: ThinkingEffort? = null,
        sessionId: String,
    ): Flow<LlmEvent> = flow {
        val protocol = connection.protocol.protocol()
        val request = protocol.buildStreamRequest(
            connection = connection,
            modelId = modelId,
            messages = messages,
            systemInstruction = systemInstruction,
            tools = tools,
            maxOutputTokens = maxOutputTokens,
            thinkingEffort = thinkingEffort,
        )
        val toolCallAccumulators = linkedMapOf<Int, MutableToolCall>()
        val reasoningAccumulators = linkedMapOf<Int, MutableReasoning>()
        var lastFinishReason: LlmFinishReason? = null
        var sawToolCalls = false
        try {
            httpClient.preparePost(request.url) {
                val headers = requestHeaders(connection, request, sessionId)
                headers.forEach { (name, value) -> header(name, value) }
                header(HttpHeaders.Accept, "text/event-stream")
                contentType(ContentType.Application.Json)
                setBody(request.body ?: "")
            }.execute { response ->
                val code = response.status.value
                if (code !in 200..299) {
                    response.bodyAsText()
                    emit(LlmEvent.Failed(mapHttpStatus(code)))
                    return@execute
                }
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(8192)
                val lineBuffer = ByteArrayOutputStream()
                var eventType: String? = null
                val dataLines = mutableListOf<String>()
                var finished = false

                suspend fun dispatchFrame(): Boolean {
                    if (dataLines.isEmpty()) {
                        eventType = null
                        return false
                    }
                    val data = dataLines.joinToString("\n")
                    val currentEvent = eventType
                    eventType = null
                    dataLines.clear()
                    return when (val event = protocol.parseStreamEvent(currentEvent, data)) {
                        is ApiStreamEvent.Delta -> {
                            event.finishReason?.let { lastFinishReason = it }
                            event.toolCallDeltas.forEach { delta ->
                                val acc = toolCallAccumulators.getOrPut(delta.index) { MutableToolCall() }
                                delta.id?.takeIf { it.isNotEmpty() }?.let { acc.id = it }
                                delta.name?.takeIf { it.isNotEmpty() }?.let { acc.name = it }
                                delta.argumentsDelta?.let { acc.arguments.append(it) }
                            }
                            event.reasoningDeltas.forEach { delta ->
                                val acc = reasoningAccumulators.getOrPut(delta.index) { MutableReasoning() }
                                delta.text?.let { acc.text.append(it) }
                                delta.signature?.let { acc.signature = it }
                                delta.redactedData?.let { acc.redactedData = it }
                            }
                            if (event.toolCalls.isNotEmpty()) {
                                sawToolCalls = true
                            }
                            if (event.thinking.isNotEmpty()) emit(LlmEvent.ThinkingDelta(event.thinking))
                            if (event.text.isNotEmpty()) emit(LlmEvent.TextDelta(event.text))
                            event.toolCalls.forEach {
                                sawToolCalls = true
                                emit(LlmEvent.ToolCall(it))
                            }
                            false
                        }
                        is ApiStreamEvent.Done -> {
                            val accumulatedCalls = buildAccumulatedToolCalls(toolCallAccumulators)
                            if (accumulatedCalls.isNotEmpty()) sawToolCalls = true
                            val finalFinishReason = resolveFinishReason(
                                event.finishReason ?: lastFinishReason,
                                sawToolCalls,
                            )
                            accumulatedCalls.forEach { emit(LlmEvent.ToolCall(it)) }
                            emit(LlmEvent.Finished(finalFinishReason, buildReasoningBlocks(reasoningAccumulators)))
                            true
                        }
                        is ApiStreamEvent.Error -> {
                            emit(LlmEvent.Failed(event.failure))
                            true
                        }
                        ApiStreamEvent.Ignore -> false
                    }
                }

                suspend fun processLine(line: String): Boolean {
                    if (line.isEmpty()) return dispatchFrame()
                    if (line.startsWith(":")) return false
                    if (line.startsWith("event:")) {
                        eventType = line.removePrefix("event:").trim()
                        return false
                    }
                    if (line.startsWith("data:")) {
                        val raw = line.removePrefix("data:")
                        dataLines.add(if (raw.startsWith(" ")) raw.substring(1) else raw)
                        return false
                    }
                    return false
                }

                fun decodeLineBytes(): String {
                    val bytes = lineBuffer.toByteArray()
                    lineBuffer.reset()
                    val length = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) {
                        bytes.size - 1
                    } else {
                        bytes.size
                    }
                    return String(bytes, 0, length, Charsets.UTF_8)
                }

                while (!finished) {
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read == -1) break
                    for (i in 0 until read) {
                        val b = buffer[i]
                        if (b == '\n'.code.toByte()) {
                            if (processLine(decodeLineBytes())) {
                                finished = true
                                break
                            }
                        } else {
                            lineBuffer.write(b.toInt())
                        }
                    }
                }
                if (!finished && lineBuffer.size() > 0) {
                    if (processLine(decodeLineBytes())) {
                        finished = true
                    }
                }
                if (!finished && dispatchFrame()) {
                    finished = true
                }
                if (!finished) {
                    val accumulatedCalls = buildAccumulatedToolCalls(toolCallAccumulators)
                    if (accumulatedCalls.isNotEmpty()) sawToolCalls = true
                    accumulatedCalls.forEach { emit(LlmEvent.ToolCall(it)) }
                    emit(
                        LlmEvent.Finished(
                            resolveFinishReason(lastFinishReason, sawToolCalls),
                            buildReasoningBlocks(reasoningAccumulators),
                        ),
                    )
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            emit(LlmEvent.Failed(mapThrowable(error)))
        }
    }.flowOn(Dispatchers.IO)

    private fun requestHeaders(
        connection: ProviderConnection,
        request: ApiHttpRequest,
        sessionId: String?,
    ): Map<String, String> = buildMap {
        putAll(request.headers)
        put(HttpHeaders.UserAgent, "Looma")
        if (connection.preset == ProviderPreset.OPENROUTER) {
            put("X-OpenRouter-Title", "Looma")
        }
        if (request.body != null && sessionId != null && isOpenCode(connection)) {
            put("x-opencode-session", "looma-$sessionId")
        }
    }

    private fun isOpenCode(connection: ProviderConnection): Boolean {
        if (connection.preset == ProviderPreset.OPENCODE_GO) return true
        val host = runCatching { URI(connection.effectiveBaseUrl()).host }.getOrNull()?.lowercase().orEmpty()
        return host == OPEN_CODE_HOST || host.endsWith(".$OPEN_CODE_HOST")
    }

    private fun mapHttpStatus(code: Int): AgentFailure = when (code) {
        401, 403 -> AgentFailure.AUTHENTICATION
        408 -> AgentFailure.TIMEOUT
        429 -> AgentFailure.RATE_LIMITED
        in 500..599 -> AgentFailure.SERVER_ERROR
        else -> AgentFailure.REQUEST_REJECTED
    }

    private fun mapThrowable(error: Throwable): AgentFailure = when (error) {
        is ModelRequestException -> error.failure
        is HttpRequestTimeoutException, is SocketTimeoutException -> AgentFailure.TIMEOUT
        is UnknownHostException, is ConnectException, is NoRouteToHostException -> AgentFailure.NETWORK
        is IOException -> AgentFailure.NETWORK
        else -> AgentFailure.UNKNOWN
    }

    private fun buildAccumulatedToolCalls(accumulators: Map<Int, MutableToolCall>): List<LlmToolCall> =
        accumulators.entries
            .sortedBy { it.key }
            .mapNotNull { (_, acc) ->
                val name = acc.name.trim()
                if (name.isEmpty()) return@mapNotNull null
                val args = acc.arguments.toString().trim().ifEmpty { "{}" }
                LlmToolCall(id = acc.id, name = name, argumentsJson = args)
            }

    private fun buildReasoningBlocks(accumulators: Map<Int, MutableReasoning>): List<LlmReasoningBlock> =
        accumulators.entries
            .sortedBy { it.key }
            .mapNotNull { (_, acc) ->
                when {
                    acc.redactedData != null -> LlmReasoningBlock(redactedData = acc.redactedData)
                    acc.signature != null -> LlmReasoningBlock(text = acc.text.toString(), signature = acc.signature)
                    else -> null
                }
            }

    private fun resolveFinishReason(reason: LlmFinishReason?, sawToolCalls: Boolean): LlmFinishReason? =
        if (sawToolCalls && (reason == null || reason == LlmFinishReason.STOP)) {
            LlmFinishReason.TOOL_CALLS
        } else {
            reason
        }

    private class MutableToolCall {
        var id: String = ""
        var name: String = ""
        val arguments = StringBuilder()
    }

    private class MutableReasoning {
        val text = StringBuilder()
        var signature: String? = null
        var redactedData: String? = null
    }

    private companion object {
        const val OPEN_CODE_HOST = "opencode.ai"
    }
}

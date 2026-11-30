package com.example.looma.data.assistant.api

import com.example.looma.data.assistant.ApiConnection
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmFinishReason
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.data.assistant.runtime.LlmEvent
import com.example.looma.data.assistant.runtime.LlmException
import com.example.looma.data.assistant.runtime.LlmMessage
import com.example.looma.data.assistant.runtime.LlmReasoningBlock
import com.example.looma.data.assistant.runtime.LlmToolCall
import com.example.looma.data.assistant.runtime.ThinkingStreamParser
import com.example.looma.data.assistant.tools.ToolSpec
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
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
import java.net.URI
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

internal class KtorApiClient(
    private val httpClient: HttpClient,
) {
    suspend fun listModels(connection: ApiConnection): Result<List<String>> {
        val protocol = connection.provider.protocol()
        return when (val result = execute(connection, protocol.buildListModelsRequest(connection))) {
            is ApiResult.Success -> Result.success(protocol.parseModelIds(result.value))
            is ApiResult.Failure -> Result.failure(LlmException(result.error))
        }
    }

    suspend fun testConnection(connection: ApiConnection): Result<Unit> = listModels(connection).map { }

    fun stream(
        connection: ApiConnection,
        modelId: String,
        messages: List<LlmMessage>,
        systemInstruction: String? = null,
        tools: List<ToolSpec> = emptyList(),
        maxOutputTokens: Int? = null,
        responseMimeType: String? = null,
        thinkingEffort: ThinkingEffort? = null,
    ): Flow<LlmEvent> = flow {
        if (!isValidBaseUrl(connection.baseUrl)) {
            emit(LlmEvent.Failed(LlmError.Failed("Invalid base URL")))
            return@flow
        }
        val protocol = connection.provider.protocol()
        val request = protocol.buildStreamRequest(
            connection = connection,
            modelId = modelId,
            messages = messages,
            systemInstruction = systemInstruction,
            tools = tools,
            maxOutputTokens = maxOutputTokens,
            responseMimeType = responseMimeType,
            thinkingEffort = thinkingEffort,
        )
        val thinkingParser = if (protocol is OpenAiCompatibleProtocol) ThinkingStreamParser() else null
        val toolCallAccumulators = linkedMapOf<Int, MutableToolCall>()
        val reasoningAccumulators = linkedMapOf<Int, MutableReasoning>()
        var lastFinishReason: LlmFinishReason? = null
        var sawToolCalls = false
        try {
            httpClient.preparePost(request.url) {
                request.headers.forEach { (k, v) -> header(k, v) }
                header(HttpHeaders.Accept, "text/event-stream")
                contentType(ContentType.Application.Json)
                setBody(request.body ?: "")
            }.execute { response ->
                val code = response.status.value
                if (code !in 200..299) {
                    val body = response.bodyAsText()
                    emit(LlmEvent.Failed(mapHttpError(code, body)))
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
                            val (visibleText, inlineThinking) = if (thinkingParser != null && event.text.isNotEmpty()) {
                                thinkingParser.feed(event.text)
                            } else {
                                event.text to ""
                            }
                            val combinedThinking = event.thinking + inlineThinking
                            if (combinedThinking.isNotEmpty()) emit(LlmEvent.ThinkingDelta(combinedThinking))
                            if (visibleText.isNotEmpty()) emit(LlmEvent.TextDelta(visibleText))
                            event.toolCalls.forEach { emit(LlmEvent.ToolCall(it)) }
                            false
                        }
                        is ApiStreamEvent.Done -> {
                            if (thinkingParser != null) {
                                val (remText, remThinking) = thinkingParser.flush()
                                if (remThinking.isNotEmpty()) emit(LlmEvent.ThinkingDelta(remThinking))
                                if (remText.isNotEmpty()) emit(LlmEvent.TextDelta(remText))
                            }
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
                            emit(LlmEvent.Failed(event.error))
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
                    if (thinkingParser != null) {
                        val (remText, remThinking) = thinkingParser.flush()
                        if (remThinking.isNotEmpty()) emit(LlmEvent.ThinkingDelta(remThinking))
                        if (remText.isNotEmpty()) emit(LlmEvent.TextDelta(remText))
                    }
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
        } catch (_: UnknownHostException) {
            emit(LlmEvent.Failed(LlmError.Offline))
        } catch (_: ConnectException) {
            emit(LlmEvent.Failed(LlmError.Offline))
        } catch (_: NoRouteToHostException) {
            emit(LlmEvent.Failed(LlmError.Offline))
        } catch (error: IOException) {
            emit(LlmEvent.Failed(LlmError.Failed(error.message)))
        } catch (error: Exception) {
            emit(LlmEvent.Failed(LlmError.Failed(error.message)))
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun execute(
        connection: ApiConnection,
        request: ApiHttpRequest,
    ): ApiResult {
        if (!isValidBaseUrl(connection.baseUrl)) {
            return ApiResult.Failure(LlmError.Failed("Invalid base URL"))
        }
        return withContext(Dispatchers.IO) {
            try {
                val response = if (request.body == null) {
                    httpClient.get(request.url) {
                        request.headers.forEach { (k, v) -> header(k, v) }
                        header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                    }
                } else {
                    httpClient.post(request.url) {
                        request.headers.forEach { (k, v) -> header(k, v) }
                        header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                        contentType(ContentType.Application.Json)
                        setBody(request.body)
                    }
                }
                val code = response.status.value
                val body = response.bodyAsText()
                if (code in 200..299) {
                    ApiResult.Success(body)
                } else {
                    ApiResult.Failure(mapHttpError(code, body))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: UnknownHostException) {
                ApiResult.Failure(LlmError.Offline)
            } catch (_: ConnectException) {
                ApiResult.Failure(LlmError.Offline)
            } catch (_: NoRouteToHostException) {
                ApiResult.Failure(LlmError.Offline)
            } catch (error: IOException) {
                ApiResult.Failure(LlmError.Failed(error.message))
            } catch (error: Exception) {
                ApiResult.Failure(LlmError.Failed(error.message))
            }
        }
    }

    private fun isValidBaseUrl(baseUrl: String): Boolean {
        val trimmed = baseUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return false
        return try {
            !URI(trimmed).host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    private fun mapHttpError(code: Int, body: String): LlmError = when (code) {
        429 -> LlmError.QuotaExceeded
        401, 403 -> LlmError.AuthFailed(extractErrorMessage(body) ?: "Authentication failed (HTTP $code)")
        else -> LlmError.Failed(extractErrorMessage(body) ?: "HTTP $code")
    }

    private fun extractErrorMessage(body: String): String? = try {
        val json = JSONObject(body)
        val nested = (json.optJSONObject("error")?.opt("message") as? String)?.trim()
        val top = (json.opt("message") as? String)?.trim()
        nested?.takeIf { it.isNotEmpty() } ?: top?.takeIf { it.isNotEmpty() }
    } catch (_: JSONException) {
        null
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

    private sealed interface ApiResult {
        data class Success(val value: String) : ApiResult
        data class Failure(val error: LlmError) : ApiResult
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
}

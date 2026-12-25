package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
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
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

data class ProviderHttpRequest(
    val url: String,
    val headers: Map<String, String>,
    val body: String,
)

data class SseFrame(
    val eventType: String?,
    val data: String,
)

class NativeModelClient(
    private val httpClient: HttpClient,
) {
    fun stream(request: ProviderHttpRequest): Flow<SseFrame> = flow {
        try {
            httpClient.preparePost(request.url) {
                request.headers.forEach { (name, value) -> header(name, value) }
                header(HttpHeaders.Accept, "text/event-stream")
                header(HttpHeaders.UserAgent, "Looma")
                contentType(ContentType.Application.Json)
                setBody(request.body)
            }.execute { response ->
                val code = response.status.value
                if (code !in 200..299) {
                    val body = response.bodyAsText()
                    throw ModelRequestException(classifyError(httpCode = code, message = body))
                }
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(8192)
                val lineBuffer = ByteArrayOutputStream()
                var eventType: String? = null
                val dataLines = mutableListOf<String>()

                suspend fun dispatchFrame() {
                    if (dataLines.isEmpty()) {
                        eventType = null
                        return
                    }
                    val data = dataLines.joinToString("\n")
                    val currentEvent = eventType
                    eventType = null
                    dataLines.clear()
                    emit(SseFrame(currentEvent, data))
                }

                suspend fun processLine(line: String) {
                    if (line.isEmpty()) {
                        dispatchFrame()
                        return
                    }
                    if (line.startsWith(":")) return
                    if (line.startsWith("event:")) {
                        eventType = line.removePrefix("event:").trim()
                        return
                    }
                    if (line.startsWith("data:")) {
                        val raw = line.removePrefix("data:")
                        dataLines.add(if (raw.startsWith(" ")) raw.substring(1) else raw)
                    }
                }

                fun decodeLine(): String {
                    val bytes = lineBuffer.toByteArray()
                    lineBuffer.reset()
                    val length = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) {
                        bytes.size - 1
                    } else {
                        bytes.size
                    }
                    return String(bytes, 0, length, Charsets.UTF_8)
                }

                while (true) {
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read == -1) break
                    for (i in 0 until read) {
                        val b = buffer[i]
                        if (b == '\n'.code.toByte()) {
                            processLine(decodeLine())
                        } else {
                            lineBuffer.write(b.toInt())
                        }
                    }
                }
                if (lineBuffer.size() > 0) processLine(decodeLine())
                dispatchFrame()
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: ModelRequestException) {
            throw error
        } catch (error: Throwable) {
            throw ModelRequestException(mapThrowable(error), error)
        }
    }.flowOn(Dispatchers.IO)
}

fun mapHttpStatus(code: Int): AgentFailure = when (code) {
    401, 403 -> AgentFailure.AUTHENTICATION
    408 -> AgentFailure.TIMEOUT
    429 -> AgentFailure.RATE_LIMITED
    in 500..599 -> AgentFailure.SERVER_ERROR
    else -> AgentFailure.REQUEST_REJECTED
}

private val AUTH_ERROR_HINTS = listOf(
    "api_key_invalid",
    "invalid_api_key",
    "invalid api key",
    "api key not valid",
    "incorrect api key",
    "invalid x-api-key",
    "unauthenticated",
    "authentication_error",
    "permission_denied",
    "permission_error",
)

private val RATE_ERROR_HINTS = listOf(
    "rate_limit",
    "rate limit",
    "insufficient_quota",
    "resource_exhausted",
    "too many requests",
)

fun classifyError(
    httpCode: Int? = null,
    status: String? = null,
    code: String? = null,
    type: String? = null,
    message: String? = null,
): AgentFailure {
    val text = listOfNotNull(status, code, type, message).joinToString(" ").lowercase()
    val codeText = code?.trim()
    val authentication = AUTH_ERROR_HINTS.any { it in text } || codeText == "401" || codeText == "403"
    val rateLimited = RATE_ERROR_HINTS.any { it in text } || codeText == "429"
    if (httpCode != null) {
        val mapped = mapHttpStatus(httpCode)
        return when {
            mapped == AgentFailure.AUTHENTICATION || authentication -> AgentFailure.AUTHENTICATION
            mapped == AgentFailure.RATE_LIMITED || rateLimited -> AgentFailure.RATE_LIMITED
            else -> mapped
        }
    }
    return when {
        authentication -> AgentFailure.AUTHENTICATION
        rateLimited -> AgentFailure.RATE_LIMITED
        else -> AgentFailure.REQUEST_REJECTED
    }
}

fun mapThrowable(error: Throwable): AgentFailure = when (error) {
    is ModelRequestException -> error.failure
    is HttpRequestTimeoutException, is SocketTimeoutException -> AgentFailure.TIMEOUT
    is UnknownHostException, is ConnectException, is NoRouteToHostException -> AgentFailure.NETWORK
    is IOException -> AgentFailure.NETWORK
    else -> AgentFailure.UNKNOWN
}

fun FunctionDeclaration.toJsonSchemaObject(): JsonObject {
    val schema = parameters?.toJsonObject()
    if (schema != null) {
        return if ("type" in schema) {
            schema
        } else {
            buildJsonObject {
                schema.forEach { (k, v) -> put(k, v) }
                put("type", "object")
            }
        }
    }
    return buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {})
    }
}

private fun Schema.toJsonObject(): JsonObject = buildJsonObject {
    type?.let { put("type", it.jsonType()) }
    description?.takeIf { it.isNotBlank() }?.let { put("description", it) }
    properties?.let { props ->
        put(
            "properties",
            buildJsonObject {
                props.forEach { (key, schema) -> put(key, schema.toJsonObject()) }
            },
        )
    }
    items?.let { put("items", it.toJsonObject()) }
    required?.takeIf { it.isNotEmpty() }?.let { req ->
        put("required", buildJsonArray { req.forEach { add(JsonPrimitive(it)) } })
    }
    enum?.takeIf { it.isNotEmpty() }?.let { values ->
        put("enum", buildJsonArray { values.forEach { add(JsonPrimitive(it)) } })
    }
    minimum?.let { put("minimum", it) }
    maximum?.let { put("maximum", it) }
}

private fun Type.jsonType(): String = when (this) {
    Type.OBJECT -> "object"
    Type.ARRAY -> "array"
    Type.STRING -> "string"
    Type.INTEGER -> "integer"
    Type.NUMBER -> "number"
    Type.BOOLEAN -> "boolean"
    Type.NULL -> "null"
    Type.TYPE_UNSPECIFIED -> "object"
}

private val providerJson = Json { ignoreUnknownKeys = true }

fun parseJsonObject(body: String): JsonObject? = try {
    providerJson.parseToJsonElement(body) as? JsonObject
} catch (_: Exception) {
    null
}

fun JsonObject.optString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

fun JsonObject.optPrimitiveString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

fun JsonObject.optInt(key: String, default: Int = 0): Int =
    (this[key] as? JsonPrimitive)?.intOrNull ?: default

fun JsonObject.optBoolean(key: String, default: Boolean = false): Boolean =
    (this[key] as? JsonPrimitive)?.booleanOrNull ?: default

fun JsonObject.optObject(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.optArray(key: String): JsonArray? = this[key] as? JsonArray

fun JsonObject.hasNonNull(key: String): Boolean = this[key].let { it != null && it !is JsonNull }

fun parseModelIdsFromData(body: String): List<String> {
    val data = parseJsonObject(body)?.optArray("data") ?: return emptyList()
    return buildList {
        for (element in data) {
            val id = (element as? JsonObject)?.optString("id")?.trim().orEmpty()
            if (id.isNotEmpty()) add(id)
        }
    }.distinct()
}

fun containsString(array: JsonArray, target: String): Boolean =
    array.any { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content == target }

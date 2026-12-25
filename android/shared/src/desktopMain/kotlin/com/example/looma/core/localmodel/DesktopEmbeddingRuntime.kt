package com.example.looma.core.localmodel

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import java.io.IOException
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.put

data class DesktopEmbeddingConfig(
    val baseUrl: String,
    val modelId: String,
    val apiKey: String = "",
    val dimensions: Int = EmbeddingRuntime.DIMENSIONS,
)

class DesktopEmbeddingRuntime(
    private val session: LocalModelSession,
    private val httpClient: HttpClient? = null,
    private val configProvider: () -> DesktopEmbeddingConfig? = { null },
    private val delegate: EmbeddingRuntime? = null,
) : EmbeddingRuntime {
    override val backend: String
        get() = delegate?.backend ?: if (isReady) "desktop-openai-compatible" else "unconfigured"

    override val dimensions: Int
        get() = delegate?.dimensions ?: configProvider()?.dimensions ?: EmbeddingRuntime.DIMENSIONS

    override val isReady: Boolean
        get() {
            if (delegate != null) return delegate.isReady
            val config = configProvider() ?: return false
            return httpClient != null && config.baseUrl.isNotBlank() && config.modelId.isNotBlank()
        }

    override suspend fun query(text: String): FloatArray {
        delegate?.let { return it.query(text) }
        return embed(EmbeddingRuntime.queryInput(text))
    }

    override suspend fun document(text: String, title: String): FloatArray {
        delegate?.let { return it.document(text, title) }
        val normalizedTitle = title.trim().ifEmpty { "none" }
        return embed(EmbeddingRuntime.documentInput(text, normalizedTitle))
    }

    override fun close() {
        runCatching { delegate?.close() }
    }

    private suspend fun embed(input: String): FloatArray = withContext(Dispatchers.IO) {
        val client = httpClient ?: throw IllegalStateException("Desktop embedding HTTP client is not configured")
        val config = configProvider()?.takeIf { it.baseUrl.isNotBlank() && it.modelId.isNotBlank() }
            ?: throw IllegalStateException("Desktop embedding runtime is not configured")
        session.use(LocalModelSession.Model.Embedding, IDLE_TIMEOUT_MS, {}) {
            val url = "${config.baseUrl.trimEnd('/')}/embeddings"
            val payload = buildJsonObject {
                put("model", config.modelId)
                put("input", input)
            }.toString()
            val response = client.post(url) {
                if (config.apiKey.isNotBlank()) {
                    header(HttpHeaders.Authorization, "Bearer ${config.apiKey.trim()}")
                }
                header(HttpHeaders.UserAgent, "Looma")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
            val code = response.status.value
            val body = response.bodyAsText()
            if (code !in 200..299) {
                throw IOException("Desktop embedding request failed with HTTP $code")
            }
            val root = embeddingJson.parseToJsonElement(body) as? JsonObject
                ?: throw IOException("Invalid desktop embedding response")
            val data = root["data"] as? JsonArray
            val first = data?.firstOrNull() as? JsonObject
            val values = first?.get("embedding") as? JsonArray
                ?: throw IOException("Missing embedding vector in response")
            val vector = FloatArray(values.size) { index ->
                (values[index] as? JsonPrimitive)?.floatOrNull ?: 0f
            }
            normalize(vector)
        }
    }

    private fun normalize(values: FloatArray): FloatArray {
        var sum = 0.0
        for (value in values) sum += value.toDouble() * value.toDouble()
        val norm = sqrt(sum)
        if (norm == 0.0) return values
        return FloatArray(values.size) { i -> (values[i] / norm).toFloat() }
    }

    private companion object {
        const val IDLE_TIMEOUT_MS = 30_000L
        val embeddingJson = Json { ignoreUnknownKeys = true }
    }
}

package com.example.looma.feature.agent.data.local

import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.put

data class DesktopEmbeddingConnectionCheck(
    val dimensions: Int,
    val message: String,
)

object DesktopLocalAiConnectionTester {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun testInference(
        httpClient: HttpClient,
        config: DesktopLocalInferenceConfig,
    ): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = config.baseUrl.trim().trimEnd('/')
        val apiKey = config.apiKey.trim()
        if (!isValidHttpUrl(baseUrl)) {
            return@withContext Result.failure(
                IllegalArgumentException("Inference base URL must start with http:// or https://"),
            )
        }
        try {
            val modelsResponse = httpClient.get("$baseUrl/models") {
                if (apiKey.isNotEmpty()) {
                    header(HttpHeaders.Authorization, "Bearer $apiKey")
                }
                header(HttpHeaders.UserAgent, "Looma")
            }
            val modelsCode = modelsResponse.status.value
            val modelsBody = modelsResponse.bodyAsText()
            if (modelsCode in 200..299) {
                val count = parseModelCount(modelsBody)
                val message = if (count != null) {
                    "Inference endpoint reachable ($count model${if (count == 1) "" else "s"} available)"
                } else {
                    "Inference endpoint reachable"
                }
                return@withContext Result.success(message)
            }
            if (modelsCode == 401 || modelsCode == 403) {
                return@withContext Result.failure(
                    IllegalStateException("Inference endpoint rejected credentials (HTTP $modelsCode)"),
                )
            }
            if (modelsCode != 404 && modelsCode != 405) {
                return@withContext Result.failure(
                    IllegalStateException("Inference endpoint returned HTTP $modelsCode"),
                )
            }

            val modelId = config.modelIdOverride?.trim()?.takeIf { it.isNotEmpty() } ?: "local-model"
            val payload = buildJsonObject {
                put("model", modelId)
                put("stream", false)
                put("max_tokens", 1)
                put(
                    "messages",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("role", "user")
                                put("content", "ping")
                            },
                        )
                    },
                )
            }.toString()
            val chatResponse = httpClient.post("$baseUrl/chat/completions") {
                if (apiKey.isNotEmpty()) {
                    header(HttpHeaders.Authorization, "Bearer $apiKey")
                }
                header(HttpHeaders.UserAgent, "Looma")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
            val chatCode = chatResponse.status.value
            chatResponse.bodyAsText()
            when {
                chatCode in 200..299 -> Result.success("Inference endpoint reachable")
                chatCode == 401 || chatCode == 403 -> Result.failure(
                    IllegalStateException("Inference endpoint rejected credentials (HTTP $chatCode)"),
                )
                else -> Result.failure(
                    IllegalStateException("Inference endpoint returned HTTP $chatCode"),
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(
                IllegalStateException(
                    "Could not reach inference endpoint: ${sanitizeMessage(error, apiKey)}",
                ),
            )
        }
    }

    suspend fun testEmbedding(
        httpClient: HttpClient,
        config: DesktopEmbeddingConfig,
    ): Result<DesktopEmbeddingConnectionCheck> = withContext(Dispatchers.IO) {
        val baseUrl = config.baseUrl.trim().trimEnd('/')
        val modelId = config.modelId.trim()
        val apiKey = config.apiKey.trim()
        if (!isValidHttpUrl(baseUrl)) {
            return@withContext Result.failure(
                IllegalArgumentException("Embedding base URL must start with http:// or https://"),
            )
        }
        if (modelId.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Embedding model ID is required"),
            )
        }
        try {
            val payload = buildJsonObject {
                put("model", modelId)
                put("input", "ping")
            }.toString()
            val response = httpClient.post("$baseUrl/embeddings") {
                if (apiKey.isNotEmpty()) {
                    header(HttpHeaders.Authorization, "Bearer $apiKey")
                }
                header(HttpHeaders.UserAgent, "Looma")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
            val code = response.status.value
            val body = response.bodyAsText()
            if (code == 401 || code == 403) {
                return@withContext Result.failure(
                    IllegalStateException("Embedding endpoint rejected credentials (HTTP $code)"),
                )
            }
            if (code !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("Embedding endpoint returned HTTP $code"),
                )
            }
            val dimensions = parseEmbeddingDimensions(body)
                ?: return@withContext Result.failure(
                    IllegalStateException("Embedding endpoint returned an invalid or empty vector"),
                )
            val message = if (config.dimensions > 0 && config.dimensions != dimensions) {
                "Embedding endpoint reachable (${dimensions}d vector; configured ${config.dimensions}d)"
            } else {
                "Embedding endpoint reachable (${dimensions}d vector)"
            }
            Result.success(DesktopEmbeddingConnectionCheck(dimensions = dimensions, message = message))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(
                IllegalStateException(
                    "Could not reach embedding endpoint: ${sanitizeMessage(error, apiKey)}",
                ),
            )
        }
    }

    private fun isValidHttpUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun parseModelCount(body: String): Int? = runCatching {
        val root = json.parseToJsonElement(body) as? JsonObject ?: return null
        (root["data"] as? JsonArray)?.size
    }.getOrNull()

    private fun parseEmbeddingDimensions(body: String): Int? = runCatching {
        val root = json.parseToJsonElement(body) as? JsonObject ?: return null
        val data = root["data"] as? JsonArray ?: return null
        val first = data.firstOrNull() as? JsonObject ?: return null
        val vector = first["embedding"] as? JsonArray ?: return null
        if (vector.isEmpty()) return null
        val valid = vector.all { (it as? JsonPrimitive)?.floatOrNull?.isFinite() == true }
        if (valid) vector.size else null
    }.getOrNull()

    private fun sanitizeMessage(error: Exception, apiKey: String): String {
        val raw = error.message?.takeIf { it.isNotBlank() } ?: error::class.simpleName ?: "Unknown error"
        val redacted = if (apiKey.isNotEmpty()) raw.replace(apiKey, "[REDACTED]") else raw
        return redacted.replace('\n', ' ').trim().take(200)
    }
}

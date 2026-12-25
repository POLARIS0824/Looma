package com.example.looma.feature.agent.data.provider

import com.example.looma.feature.agent.domain.AgentFailure
import com.example.looma.feature.agent.domain.ModelRequestException
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderProtocol
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

class ProviderCatalogClient(
    private val httpClient: HttpClient,
) {
    suspend fun listModels(connection: ProviderConnection): List<String> = withContext(Dispatchers.IO) {
        val protocol = connection.protocol
        val url = when (protocol) {
            ProviderProtocol.OPENAI_CHAT -> "${connection.effectiveBaseUrl()}/models"
            ProviderProtocol.ANTHROPIC_MESSAGES -> "${v1Base(connection)}/models"
            ProviderProtocol.GEMINI_CONTENT -> "${v1BetaBase(connection)}/models"
        }
        val response = try {
            httpClient.get(url) {
                headersFor(connection).forEach { (name, value) -> header(name, value) }
                header(HttpHeaders.UserAgent, "Looma")
                header(HttpHeaders.Accept, "application/json")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            throw ModelRequestException(catalogFailure(error), error)
        }
        val code = response.status.value
        val body = response.bodyAsText()
        if (code !in 200..299) throw ModelRequestException(mapHttpStatus(code))
        try {
            when (protocol) {
                ProviderProtocol.GEMINI_CONTENT -> parseGeminiModelIds(body)
                else -> parseModelIdsFromData(body)
            }
        } catch (_: Exception) {
            throw ModelRequestException(AgentFailure.PROVIDER_ERROR)
        }
    }

    private fun headersFor(connection: ProviderConnection): Map<String, String> = buildMap {
        val key = connection.apiKey.trim()
        when (connection.protocol) {
            ProviderProtocol.OPENAI_CHAT -> {
                if (key.isNotEmpty()) put("Authorization", "Bearer $key")
            }
            ProviderProtocol.ANTHROPIC_MESSAGES -> {
                put("anthropic-version", "2023-06-01")
                if (key.isNotEmpty()) put("x-api-key", key)
            }
            ProviderProtocol.GEMINI_CONTENT -> {
                if (key.isNotEmpty()) put("x-goog-api-key", key)
            }
        }
    }

    private fun catalogFailure(error: Throwable): AgentFailure = when (error) {
        is ModelRequestException -> error.failure
        is HttpRequestTimeoutException, is SocketTimeoutException -> AgentFailure.TIMEOUT
        is UnknownHostException, is ConnectException, is NoRouteToHostException -> AgentFailure.NETWORK
        is IOException -> AgentFailure.NETWORK
        else -> AgentFailure.UNKNOWN
    }

    private fun v1Base(connection: ProviderConnection): String {
        val base = connection.effectiveBaseUrl()
        return if (base.endsWith("/v1")) base else "$base/v1"
    }

    private fun v1BetaBase(connection: ProviderConnection): String {
        val base = connection.effectiveBaseUrl()
        return if (base.endsWith("/v1beta")) base else "$base/v1beta"
    }

    private fun parseGeminiModelIds(body: String): List<String> {
        val models = parseJsonObject(body)?.optArray("models") ?: return emptyList()
        return buildList {
            for (element in models) {
                val entry = element as? JsonObject ?: continue
                val methods = entry.optArray("supportedGenerationMethods")
                if (methods != null && !containsString(methods, "generateContent")) continue
                val id = entry.optString("name")?.trim().orEmpty().removePrefix("models/").trim()
                if (id.isNotEmpty()) add(id)
            }
        }.distinct()
    }
}

package com.example.looma.feature.agent.data

import com.example.looma.feature.agent.domain.AgentMessage
import com.example.looma.feature.agent.domain.AgentMessageRole
import com.example.looma.feature.agent.domain.AgentSessionSummary
import com.example.looma.feature.agent.domain.AgentToolCall
import com.example.looma.feature.agent.domain.AgentToolStatus
import com.google.adk.kt.events.Event
import com.google.adk.kt.sessions.Session
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

internal object SessionEventMapper {
    const val STATE_TITLE_KEY = "looma:title"
    private const val MAX_TITLE_CHARS = 72

    fun deriveTitle(prompt: String): String =
        prompt.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
            .take(MAX_TITLE_CHARS)

    fun toSummary(session: Session, fallbackEvents: List<Event> = emptyList()): AgentSessionSummary {
        val stateTitle = (session.state[STATE_TITLE_KEY] as? String)?.trim().orEmpty()
        val title = stateTitle.ifEmpty {
            val events = session.events.ifEmpty { fallbackEvents }
            val firstUserText = events.firstOrNull { event ->
                event.actions.compaction == null &&
                    event.author == "user" &&
                    event.visibleText().isNotBlank()
            }?.visibleText().orEmpty()
            deriveTitle(firstUserText)
        }
        return AgentSessionSummary(
            sessionId = session.key.id.orEmpty(),
            title = title,
            updatedAtMillis = session.lastUpdateTime.toEpochMilliseconds(),
        )
    }

    fun toMessages(events: List<Event>, startId: Long = 1L): List<AgentMessage> {
        val messages = mutableListOf<AgentMessage>()
        var nextId = startId

        for (event in events) {
            if (event.partial) continue
            if (event.actions.compaction != null) continue
            val content = event.content ?: continue
            val isUserAuthor = event.author == "user" || content.role?.equals("user", ignoreCase = true) == true
            val calls = event.functionCalls()
            val responses = event.functionResponses()
            val text = event.visibleText()
            val thought = event.thoughtText()

            if (responses.isNotEmpty()) {
                val lastAssistantIndex = messages.indexOfLast { it.role == AgentMessageRole.ASSISTANT }
                if (lastAssistantIndex >= 0) {
                    val assistant = messages[lastAssistantIndex]
                    val updatedTools = assistant.tools.toMutableList()
                    responses.forEach { response ->
                        val error = response.response["error"]
                        val failed = error != null && error.toString().isNotBlank()
                        val status = if (failed) AgentToolStatus.FAILED else AgentToolStatus.SUCCEEDED
                        val output = response.response.toJsonValue().toString()
                        val byId = response.id?.let { id -> updatedTools.indexOfFirst { it.id == id } } ?: -1
                        val idx = if (byId >= 0) {
                            byId
                        } else {
                            updatedTools.indexOfLast { it.isRunning && it.name == response.name }
                        }
                        if (idx >= 0) {
                            updatedTools[idx] = updatedTools[idx].copy(output = output, status = status)
                        } else {
                            updatedTools += AgentToolCall(
                                id = response.id?.takeIf { it.isNotBlank() } ?: "result:${event.id}:${response.name}",
                                name = response.name,
                                argumentsJson = "{}",
                                output = output,
                                status = status,
                            )
                        }
                    }
                    messages[lastAssistantIndex] = assistant.copy(tools = updatedTools)
                }
                continue
            }

            if (isUserAuthor) {
                if (text.isNotBlank()) {
                    messages += AgentMessage(
                        id = nextId++,
                        role = AgentMessageRole.USER,
                        text = text,
                    )
                }
                continue
            }

            if (text.isEmpty() && thought.isEmpty() && calls.isEmpty()) continue
            val mappedCalls = calls.mapIndexedNotNull { index, call ->
                if (call.name.isBlank()) return@mapIndexedNotNull null
                val callId = call.id?.takeIf { it.isNotBlank() } ?: "${event.id}:call:$index"
                AgentToolCall(
                    id = callId,
                    name = call.name,
                    argumentsJson = call.args.toJsonValue().toString(),
                    status = AgentToolStatus.RUNNING,
                )
            }
            val previous = messages.lastOrNull()
            if (previous != null && previous.role == AgentMessageRole.ASSISTANT) {
                val mergedText = when {
                    previous.text.isEmpty() -> text
                    text.isEmpty() -> previous.text
                    else -> "${previous.text}\n\n$text"
                }
                val mergedThinking = when {
                    previous.thinking.isEmpty() -> thought
                    thought.isEmpty() -> previous.thinking
                    else -> "${previous.thinking}\n\n$thought"
                }
                messages[messages.lastIndex] = previous.copy(
                    text = mergedText,
                    thinking = mergedThinking,
                    tools = previous.tools + mappedCalls,
                )
            } else {
                messages += AgentMessage(
                    id = nextId++,
                    role = AgentMessageRole.ASSISTANT,
                    text = text,
                    thinking = thought,
                    tools = mappedCalls,
                )
            }
        }

        return messages.map { message ->
            if (message.role == AgentMessageRole.ASSISTANT && message.tools.any { it.isRunning }) {
                message.copy(
                    tools = message.tools.map { call ->
                        if (call.isRunning) call.copy(status = AgentToolStatus.SUCCEEDED) else call
                    },
                )
            } else {
                message
            }
        }
    }
}

internal fun Event.visibleText(): String =
    content?.parts.orEmpty()
        .filter { it.thought != true }
        .mapNotNull { it.text }
        .joinToString("")

internal fun Event.thoughtText(): String =
    content?.parts.orEmpty()
        .filter { it.thought == true }
        .mapNotNull { it.text }
        .joinToString("")

internal fun Any?.toJsonValue(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is Map<*, *> -> buildJsonObject {
        for ((key, value) in this@toJsonValue) {
            if (key is String) put(key, value.toJsonValue())
        }
    }
    is Iterable<*> -> buildJsonArray {
        for (value in this@toJsonValue) add(value.toJsonValue())
    }
    is Array<*> -> buildJsonArray {
        for (value in this@toJsonValue) add(value.toJsonValue())
    }
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is String -> JsonPrimitive(this)
    else -> JsonPrimitive(toString())
}

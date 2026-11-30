package com.example.looma.data.assistant.history

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class AskConversationSummary(
    val id: String,
    val vaultId: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val modelId: String?,
    val thinkingEffort: String? = null,
)

internal data class StoredToolCall(
    val id: String,
    val toolName: String,
    val argumentsJson: String,
    val output: String?,
    val isError: Boolean,
)

internal data class StoredChatMessage(
    val id: String,
    val role: String,
    val text: String,
    val thinking: String,
    val origin: String?,
    val errorCode: String?,
    val savedNotePath: String?,
    val createdAt: Long,
    val fallbackUsed: Boolean = false,
    val toolCalls: List<StoredToolCall> = emptyList(),
)

internal interface AskHistoryRepository {
    fun conversations(vaultId: String): Flow<List<AskConversationSummary>>
    suspend fun loadMessages(conversationId: String): List<StoredChatMessage>
    suspend fun saveConversation(summary: AskConversationSummary, messages: List<StoredChatMessage>)
    suspend fun deleteConversation(conversationId: String)
}

internal class RoomAskHistoryRepository(
    private val dao: AskHistoryDao,
) : AskHistoryRepository {

    override fun conversations(vaultId: String): Flow<List<AskConversationSummary>> =
        dao.conversationsForVault(vaultId).map { list -> list.map(AskConversationEntity::toSummary) }

    override suspend fun loadMessages(conversationId: String): List<StoredChatMessage> =
        dao.messagesForConversation(conversationId).map(AskMessageEntity::toStored)

    override suspend fun saveConversation(summary: AskConversationSummary, messages: List<StoredChatMessage>) {
        dao.saveConversation(
            conversation = summary.toEntity(),
            messages = messages.mapIndexed { index, msg -> msg.toEntity(summary.id, index) },
        )
    }

    override suspend fun deleteConversation(conversationId: String) {
        dao.deleteConversation(conversationId)
    }
}

private fun AskConversationEntity.toSummary(): AskConversationSummary = AskConversationSummary(
    id = id,
    vaultId = vaultId,
    title = title,
    createdAt = createdAt,
    updatedAt = updatedAt,
    modelId = modelId,
    thinkingEffort = thinkingEffort,
)

private fun AskConversationSummary.toEntity(): AskConversationEntity = AskConversationEntity(
    id = id,
    vaultId = vaultId,
    title = title,
    createdAt = createdAt,
    updatedAt = updatedAt,
    modelId = modelId,
    thinkingEffort = thinkingEffort,
)

private fun AskMessageEntity.toStored(): StoredChatMessage = StoredChatMessage(
    id = id,
    role = role,
    text = text,
    thinking = thinking,
    origin = origin,
    errorCode = errorCode,
    savedNotePath = savedNotePath,
    createdAt = createdAt,
    fallbackUsed = fallbackUsed,
    toolCalls = decodeToolCalls(toolCallsJson),
)

private fun StoredChatMessage.toEntity(conversationId: String, orderIndex: Int): AskMessageEntity = AskMessageEntity(
    id = id,
    conversationId = conversationId,
    orderIndex = orderIndex,
    role = role,
    text = text,
    thinking = thinking,
    origin = origin,
    errorCode = errorCode,
    savedNotePath = savedNotePath,
    createdAt = createdAt,
    fallbackUsed = fallbackUsed,
    toolCallsJson = encodeToolCalls(toolCalls),
)

private fun encodeToolCalls(calls: List<StoredToolCall>): String {
    if (calls.isEmpty()) return ""
    val array = JSONArray()
    for (call in calls) {
        val obj = JSONObject()
            .put("id", call.id)
            .put("toolName", call.toolName)
            .put("argumentsJson", call.argumentsJson)
            .put("isError", call.isError)
        if (call.output != null) obj.put("output", call.output)
        array.put(obj)
    }
    return array.toString()
}

private fun decodeToolCalls(raw: String): List<StoredToolCall> {
    if (raw.isBlank()) return emptyList()
    return try {
        val array = JSONArray(raw)
        buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("toolName").takeIf { it.isNotBlank() } ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: "tool-$i"
                val args = obj.optString("argumentsJson", "{}")
                val output = if (obj.isNull("output")) null else obj.optString("output", "")
                val isError = obj.optBoolean("isError", false)
                add(StoredToolCall(id = id, toolName = name, argumentsJson = args, output = output, isError = isError))
            }
        }
    } catch (_: JSONException) {
        emptyList()
    }
}

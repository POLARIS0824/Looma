package com.example.looma.data.assistant.tools

import com.example.looma.data.assistant.runtime.LlmToolCall
import kotlinx.coroutines.CancellationException
import org.json.JSONException
import org.json.JSONObject

internal data class ParsedToolCall(
    val name: String,
    val argumentsJson: String,
    val id: String = "",
)

internal class ToolDispatcher {
    suspend fun dispatch(
        provider: ToolsProvider,
        call: ParsedToolCall,
    ): ToolResult = dispatch(provider, call.name, call.argumentsJson)

    suspend fun dispatch(
        provider: ToolsProvider,
        name: String,
        rawArgsJson: String,
    ): ToolResult {
        val tool = findTool(provider, name)
            ?: return ToolResult(
                output = "Unknown tool: $name. Available tools: ${provider.tools().joinToString(", ") { it.spec.name }}",
                isError = true,
            )
        val args = if (rawArgsJson.isBlank()) {
            JSONObject()
        } else {
            extractJsonObject(rawArgsJson)
                ?: return ToolResult(output = "Invalid JSON arguments for $name: $rawArgsJson", isError = true)
        }
        return try {
            tool.execute(args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult(output = e.message ?: "Tool execution failed", isError = true)
        }
    }

    fun fromNativeToolCalls(toolCalls: List<LlmToolCall>): List<ParsedToolCall> =
        toolCalls.map { call ->
            ParsedToolCall(
                name = call.name,
                argumentsJson = call.argumentsJson.ifBlank { "{}" },
                id = call.id,
            )
        }

    fun isReadOnly(provider: ToolsProvider, name: String): Boolean =
        findTool(provider, name)?.spec?.readOnly ?: true

    fun extractToolCalls(rawModelOutput: String, provider: ToolsProvider? = null): List<ParsedToolCall> {
        val trimmed = rawModelOutput.trim()
        if (trimmed.isEmpty()) return emptyList()

        val results = mutableListOf<ParsedToolCall>()
        var index = 0
        while (index < trimmed.length) {
            val start = trimmed.indexOf('{', index)
            if (start < 0) break
            val end = findMatchingBrace(trimmed, start)
            if (end < 0) {
                index = start + 1
                continue
            }
            val candidate = trimmed.substring(start, end + 1)
            val json = tryParseObject(candidate)
            if (json != null) {
                val parsed = parseToolCallObject(json, provider)
                if (parsed != null) {
                    results.add(parsed)
                    index = end + 1
                    continue
                }
            }
            index = start + 1
        }
        return results
    }

    private fun parseToolCallObject(json: JSONObject, provider: ToolsProvider?): ParsedToolCall? {
        val toolName = if (json.isNull("tool")) "" else json.optString("tool").trim()
        val nameKey = if (json.isNull("name")) "" else json.optString("name").trim()
        val hasArgs = json.has("arguments") || json.has("args") || json.has("parameters")
        val name = toolName.ifEmpty { if (hasArgs) nameKey else "" }
        if (name.isEmpty()) return null
        if (provider != null && findTool(provider, name) == null) return null
        val argsKey = when {
            json.has("arguments") -> "arguments"
            json.has("args") -> "args"
            json.has("parameters") -> "parameters"
            else -> null
        }
        val argsStr = when {
            argsKey == null || json.isNull(argsKey) -> "{}"
            json.optJSONObject(argsKey) != null -> json.optJSONObject(argsKey)!!.toString()
            else -> json.optString(argsKey)
        }
        return ParsedToolCall(name = name, argumentsJson = argsStr)
    }

    private fun findMatchingBrace(text: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    fun extractJsonObject(raw: String): JSONObject? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        tryParseObject(trimmed)?.let { return it }

        val unfenced = stripCodeFence(trimmed)
        if (unfenced != trimmed) {
            tryParseObject(unfenced)?.let { return it }
        }

        val start = unfenced.indexOf('{')
        if (start < 0) return null
        val end = findMatchingBrace(unfenced, start)
        if (end < 0) return null
        return tryParseObject(unfenced.substring(start, end + 1))
    }

    private fun findTool(provider: ToolsProvider, name: String): AgentTool? {
        val target = normalizeName(name)
        return provider.tools().firstOrNull { normalizeName(it.spec.name) == target }
    }

    private fun normalizeName(name: String): String =
        name.trim().lowercase().replace("-", "").replace("_", "")

    private fun stripCodeFence(text: String): String {
        val fenceStart = text.indexOf("```")
        if (fenceStart < 0) return text
        val lineEnd = text.indexOf('\n', fenceStart)
        if (lineEnd < 0) return text
        val fenceEnd = text.lastIndexOf("```")
        if (fenceEnd <= lineEnd) return text
        return text.substring(lineEnd + 1, fenceEnd).trim()
    }

    private fun tryParseObject(text: String): JSONObject? =
        try {
            JSONObject(text)
        } catch (_: JSONException) {
            null
        }
}

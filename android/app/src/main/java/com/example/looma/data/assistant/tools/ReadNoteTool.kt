package com.example.looma.data.assistant.tools

import com.example.looma.data.note.NoteRepository
import com.example.looma.data.vault.VaultRepository
import com.example.looma.domain.model.NoteId
import com.example.looma.domain.model.NotePath
import org.json.JSONObject

internal class ReadNoteTool(
    private val gateway: VaultToolGateway,
) : AgentTool {
    constructor(vaults: VaultRepository, notes: NoteRepository) :
        this(DefaultVaultToolGateway(vaults, notes))

    override val spec = ToolSpec(
        name = TOOL_NAME,
        description = "Read the contents of a note in the vault by its relative path. Long notes can be read in parts with offset and max_chars.",
        parametersSchemaJson = """{"type":"object","properties":{"path":{"type":"string","description":"Relative path of the note, e.g. 'folder/note.md'. The .md suffix is optional."},"offset":{"type":"integer","description":"Character offset to start reading from (default 0)."},"max_chars":{"type":"integer","description":"Maximum characters of note body to return. Omit to read the whole note."}},"required":["path"]}""",
    )

    override suspend fun execute(args: JSONObject): ToolResult {
        val path = normalizeNotePath(args.optNonNullString("path"))
        validateVisibleNotePath(path)?.let { return ToolResult(it, isError = true) }
        val offset = args.optInt("offset", 0).coerceAtLeast(0)
        val maxChars = args.optInt("max_chars", Int.MAX_VALUE).let { if (it <= 0) Int.MAX_VALUE else it }

        return executeVaultTool(gateway, "Failed to read note '$path'.") { vault ->
            val note = gateway.readNote(NoteId(vault.id, NotePath(path)))
            val body = note.content
            val start = offset.coerceAtMost(body.length)
            val end = (start.toLong() + maxChars).coerceAtMost(body.length.toLong()).toInt()
            val partial = start > 0 || end < body.length
            val tagsText = if (note.tags.isEmpty()) "none" else note.tags.joinToString(", ")

            val output = buildString {
                appendLine("Path: ${note.id.path.relativePath}")
                appendLine("Title: ${note.title}")
                appendLine("Tags: $tagsText")
                appendLine()
                append(body, start, end)
                if (partial) {
                    appendLine()
                    appendLine()
                    append("[Showing characters $start-$end of ${body.length}]")
                }
            }.trimEnd()
            ToolResult(output)
        }
    }

    companion object {
        const val TOOL_NAME = "read_note"
    }
}

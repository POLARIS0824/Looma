package com.example.looma.data.assistant.tools

import com.example.looma.data.note.NoteRepository
import com.example.looma.data.note.VaultFileException
import com.example.looma.data.note.VaultFileFailure
import com.example.looma.data.vault.VaultRepository
import com.example.looma.domain.model.FolderPath
import org.json.JSONObject

internal class CreateNoteTool(
    private val gateway: VaultToolGateway,
) : AgentTool {
    constructor(vaults: VaultRepository, notes: NoteRepository) :
        this(DefaultVaultToolGateway(vaults, notes))

    override val spec = ToolSpec(
        name = TOOL_NAME,
        description = "Create a new Markdown note in the current vault. Invalid filename characters are replaced, and a numeric suffix is added if the name is taken.",
        parametersSchemaJson = """{"type":"object","properties":{"title":{"type":"string","description":"Note title, used as the filename."},"content":{"type":"string","description":"Markdown body of the new note."},"folder":{"type":"string","description":"Optional folder path, e.g. 'projects/2025'. Missing folders are created. Defaults to the vault root."}},"required":["title","content"]}""",
        readOnly = false,
    )

    override suspend fun execute(args: JSONObject): ToolResult {
        val title = args.optNonNullString("title").trim()
        val content = args.optNonNullString("content")
        val folder = normalizeFolderPath(args.optNonNullString("folder"))
        if (title.isEmpty() && content.isBlank()) {
            return ToolResult("Provide a title or some content.", isError = true)
        }

        return executeVaultTool(gateway, "Failed to create note '$title'.") { vault ->
            val created = try {
                gateway.createWithContent(vault, title, content, FolderPath(folder))
            } catch (e: VaultFileException) {
                return@executeVaultTool ToolResult(e.describe(folder), isError = true)
            }
            ToolResult("Created note: ${created.id.path.relativePath}")
        }
    }

    private fun VaultFileException.describe(folder: String): String = when (failure) {
        VaultFileFailure.INVALID_PATH -> "Folder '$folder' is not a valid visible vault folder."
        VaultFileFailure.NAME_TAKEN -> "Too many notes with this title already exist. Use a different title."
        else -> "Failed to create note (${failure.name})."
    }

    companion object {
        const val TOOL_NAME = "create_note"
    }
}

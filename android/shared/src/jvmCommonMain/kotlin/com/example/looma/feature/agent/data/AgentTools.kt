package com.example.looma.feature.agent.data

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.VaultFileException
import com.example.looma.core.note.VaultFileFailure
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.agent.domain.AgentToolNames
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.api.NoteSearchHit
import com.example.looma.feature.search.api.NoteSearchOutcome
import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

fun loomaAgentTools(
    vaultId: VaultId,
    notes: NoteStore,
    vaults: VaultProvider,
    search: NoteSearch,
    beforeSearch: suspend () -> Unit = {},
): List<BaseTool> = listOf(
    SearchNotesTool(vaultId, vaults, search, beforeSearch),
    ReadNoteTool(vaultId, notes, vaults),
    SemanticSearchTool(vaultId, vaults, search, beforeSearch),
)

private class SearchNotesTool(
    private val vaultId: VaultId,
    private val vaults: VaultProvider,
    private val search: NoteSearch,
    private val beforeSearch: suspend () -> Unit,
) : BaseTool(
    name = AgentToolNames.SEARCH_NOTES,
    description = "Search notes in the current vault by keyword or phrase across titles, tags, and body text. " +
        "Returns relative note paths, titles, tags, and short snippets. Use this for keyword lookup. Read-only.",
) {
    override fun declaration(): FunctionDeclaration = FunctionDeclaration(
        name = name,
        description = description,
        parameters = objectSchema(
            properties = mapOf(
                "query" to stringSchema("Keyword or phrase to find in the current vault."),
                "limit" to intSchema("Maximum number of notes to return. Defaults to 5.", 1.0, 10.0),
            ),
            required = listOf("query"),
        ),
    )

    override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any {
        val query = queryArgument(args) ?: return invalidQuery()
        val limit = intArgument(args, "limit", default = 5, min = 1, max = 10)
        if (!vaults.isCurrent(vaultId)) return vaultChanged()
        beforeSearch()
        if (!vaults.isCurrent(vaultId)) return vaultChanged()
        return when (val outcome = search.keyword(query, limit)) {
            is NoteSearchOutcome.Found -> mapOf(
                "query" to query,
                "notes" to outcome.hits.filter { it.id.vaultId == vaultId }.map(::keywordHit),
            )
            is NoteSearchOutcome.Unavailable -> unavailable(outcome)
        }
    }
}

private class ReadNoteTool(
    private val vaultId: VaultId,
    private val notes: NoteStore,
    private val vaults: VaultProvider,
) : BaseTool(
    name = AgentToolNames.READ_NOTE,
    description = "Read the Markdown text of one note in the current vault, using the relative path returned by " +
        "a search tool. Returns the title, tags, bounded content, and a truncated flag. Read-only.",
) {
    override fun declaration(): FunctionDeclaration = FunctionDeclaration(
        name = name,
        description = description,
        parameters = objectSchema(
            properties = mapOf(
                "path" to stringSchema("Relative path of a note from the current vault, exactly as returned by search."),
            ),
            required = listOf("path"),
        ),
    )

    override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any {
        val rawPath = (args["path"] as? String)?.trim().orEmpty()
        val path = normalizeSafeRelativePath(rawPath)
            ?: return toolError("invalid_path", "path must be a relative note path returned by a search tool")
        if (!vaults.isCurrent(vaultId)) return vaultChanged()
        val id = NoteId(vaultId, NotePath(path))

        val note = try {
            notes.read(id)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: VaultFileException) {
            if (!vaults.isCurrent(vaultId)) return vaultChanged()
            return when (error.failure) {
                VaultFileFailure.NOT_FOUND ->
                    toolError("note_not_found", "no readable note exists at that path in the current vault")
                VaultFileFailure.INVALID_PATH ->
                    toolError("invalid_path", "path must be a relative note path returned by a search tool")
                else ->
                    toolError("note_unreadable", "the note could not be read")
            }
        } catch (_: IOException) {
            if (!vaults.isCurrent(vaultId)) return vaultChanged()
            return toolError("note_unreadable", "the note could not be read")
        } catch (_: IllegalArgumentException) {
            if (!vaults.isCurrent(vaultId)) return vaultChanged()
            return toolError("note_unreadable", "the note could not be read")
        } catch (_: IllegalStateException) {
            if (!vaults.isCurrent(vaultId)) return vaultChanged()
            return toolError("note_unreadable", "the note could not be read")
        }
        if (!vaults.isCurrent(vaultId)) return vaultChanged()

        val content = note.content
        val bounded = content.capped(MAX_NOTE_CHARACTERS)
        return mapOf(
            "path" to path,
            "title" to note.title,
            "tags" to note.tags.take(MAX_TAGS).sorted(),
            "content" to bounded,
            "truncated" to (bounded.length < content.length),
        )
    }
}

private class SemanticSearchTool(
    private val vaultId: VaultId,
    private val vaults: VaultProvider,
    private val search: NoteSearch,
    private val beforeSearch: suspend () -> Unit,
) : BaseTool(
    name = AgentToolNames.SEMANTIC_SEARCH,
    description = "Search indexed notes in the current vault by meaning using the on-device semantic index. " +
        "Returns relevant passages with relative paths, titles, sections, excerpts, and similarity scores. " +
        "Use this for conceptual questions, not exact keyword lookup. Read-only.",
) {
    override fun declaration(): FunctionDeclaration = FunctionDeclaration(
        name = name,
        description = description,
        parameters = objectSchema(
            properties = mapOf(
                "query" to stringSchema("Natural-language description of the topic or meaning to search for."),
                "limit" to intSchema("Maximum number of passages to return. Defaults to 4.", 1.0, 5.0),
            ),
            required = listOf("query"),
        ),
    )

    override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any {
        val query = queryArgument(args) ?: return invalidQuery()
        val limit = intArgument(args, "limit", default = 4, min = 1, max = 5)
        if (!vaults.isCurrent(vaultId)) return vaultChanged()
        beforeSearch()
        if (!vaults.isCurrent(vaultId)) return vaultChanged()
        return when (val outcome = search.semantic(query, limit)) {
            is NoteSearchOutcome.Found -> mapOf(
                "query" to query,
                "results" to outcome.hits.filter { it.id.vaultId == vaultId }.map(::semanticHit),
            )
            is NoteSearchOutcome.Unavailable -> unavailable(outcome)
        }
    }
}

private fun objectSchema(properties: Map<String, Schema>, required: List<String>): Schema = Schema(
    type = Type.OBJECT,
    properties = properties,
    required = required,
)

private fun stringSchema(description: String): Schema =
    Schema(type = Type.STRING, description = description)

private fun intSchema(description: String, minimum: Double, maximum: Double): Schema = Schema(
    type = Type.INTEGER,
    description = description,
    minimum = minimum,
    maximum = maximum,
)

private fun queryArgument(args: Map<String, Any?>): String? {
    val query = (args["query"] as? String)?.trim().orEmpty()
    return query.takeIf { it.isNotEmpty() && it.length <= MAX_QUERY_CHARACTERS }
}

private fun invalidQuery(): Map<String, Any?> =
    toolError("invalid_query", "query must contain between 1 and $MAX_QUERY_CHARACTERS characters")

private fun intArgument(
    args: Map<String, Any?>,
    key: String,
    default: Int,
    min: Int,
    max: Int,
): Int {
    val raw = args[key]
    val value = when (raw) {
        is Number -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    } ?: default
    return value.coerceIn(min, max)
}

private fun keywordHit(hit: NoteSearchHit): Map<String, Any?> = mapOf(
    "path" to hit.id.path.relativePath,
    "title" to hit.title.capped(MAX_TITLE_CHARACTERS),
    "tags" to hit.tags.take(MAX_TAGS),
    "snippet" to hit.snippet.capped(MAX_KEYWORD_SNIPPET_CHARACTERS),
)

private fun semanticHit(hit: NoteSearchHit): Map<String, Any?> = mapOf(
    "path" to hit.id.path.relativePath,
    "title" to hit.title.capped(MAX_TITLE_CHARACTERS),
    "section" to hit.section.orEmpty().capped(MAX_TITLE_CHARACTERS),
    "excerpt" to hit.snippet.capped(MAX_SEMANTIC_EXCERPT_CHARACTERS),
    "similarity" to ((hit.similarity ?: 0.0).coerceIn(0.0, 1.0) * 1000).roundToInt() / 1000.0,
)

private fun unavailable(outcome: NoteSearchOutcome.Unavailable): Map<String, Any?> {
    val reason = outcome.reason.name.lowercase()
    val message = when (outcome.reason.name) {
        "MODEL_MISSING" -> "the on-device embedding model has not been downloaded"
        "INDEX_MISSING" -> "the semantic index has not been built for this vault"
        "INDEX_INCOMPLETE" -> "the semantic index is incomplete or being updated"
        "UNSUPPORTED_DEVICE" -> "semantic search is not supported on this device"
        "BUSY" -> "the local embedding model is busy; try again shortly"
        "VAULT_CHANGED" -> "the active vault changed; this search cannot continue"
        else -> "semantic search is unavailable"
    }
    return mapOf("error" to "semantic_unavailable", "reason" to reason, "message" to message)
}

private fun toolError(code: String, message: String): Map<String, Any?> =
    mapOf("error" to code, "message" to message)

private fun vaultChanged(): Map<String, Any?> =
    toolError("vault_changed", "the active vault changed; this run cannot continue in the original vault")

private suspend fun VaultProvider.isCurrent(expected: VaultId): Boolean = try {
    requireCurrentVault().id == expected
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    false
}

private fun isSafeRelativePath(path: String): Boolean =
    normalizeSafeRelativePath(path) != null

private fun normalizeSafeRelativePath(path: String): String? {
    if (path.isEmpty() || path.length > MAX_PATH_CHARACTERS || '\u0000' in path) return null
    if (path.startsWith('/') || path.startsWith('\\')) return null
    if (path.length >= 2 && path[0].isLetter() && path[1] == ':') return null
    val normalized = path.replace('\\', '/')
    if (normalized.endsWith('/')) return null
    val segments = normalized.split('/')
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
    if (!normalized.endsWith(".md", ignoreCase = true)) return null
    return normalized
}

private fun String.capped(max: Int): String {
    if (length <= max) return this
    var end = max
    if (end > 0 && this[end - 1].isHighSurrogate()) end -= 1
    return substring(0, end)
}

private const val MAX_QUERY_CHARACTERS = 512
private const val MAX_NOTE_CHARACTERS = 8000
private const val MAX_KEYWORD_SNIPPET_CHARACTERS = 800
private const val MAX_SEMANTIC_EXCERPT_CHARACTERS = 1200
private const val MAX_TITLE_CHARACTERS = 200
private const val MAX_TAGS = 24
private const val MAX_PATH_CHARACTERS = 1024

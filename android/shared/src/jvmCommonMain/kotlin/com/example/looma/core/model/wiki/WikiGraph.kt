package com.example.looma.core.model.wiki

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.removeMarkdownSuffix

data class WikiNote(
    val id: NoteId,
    val title: String,
)

data class Backlink(
    val id: NoteId,
    val title: String,
)

data class WikiContext(
    private val targets: Map<String, NoteId> = emptyMap(),
    val backlinks: List<Backlink> = emptyList(),
    val linkables: List<WikiNote> = emptyList(),
    private val sourcePath: NotePath? = null,
    private val notes: List<WikiNote> = emptyList(),
    private val byPath: Map<String, WikiNote>? = null,
    private val byName: Map<String, List<WikiNote>>? = null,
    private val bySuffix: Map<String, List<WikiNote>>? = null,
    private val byExactPath: Map<NotePath, NoteId>? = null,
) {
    fun localNote(destination: String): NoteId? {
        val path = LocalNoteLink.resolve(sourcePath ?: return null, destination) ?: return null
        if (byExactPath != null) return byExactPath[path]
        return notes.firstOrNull { it.id.path == path }?.id
    }

    fun resolve(target: String): NoteId? {
        targets[normalizeWikiName(target)]?.let { return it }
        val from = sourcePath ?: return null
        return resolveWikiTarget(target, from, notes, byPath, byName, bySuffix)
    }

    companion object {
        val Empty = WikiContext()
    }
}

/**
 * 负责把全库笔记和出链构建成内存图，支持按最短路径 + 同目录优先规则解析 [[target]]，
 * 并计算单篇笔记的 WikiContext（出链映射、反链列表、可链接笔记列表）
 */
class WikiGraph(
    notes: List<WikiNote>,
    private val linksByNote: Map<NoteId, List<String>>,
) {
    private val byPath: Map<String, WikiNote>
    private val byName: Map<String, List<WikiNote>>
    private val bySuffix: Map<String, List<WikiNote>>
    private val byExactPath: Map<NotePath, NoteId>
    private val all: List<WikiNote>
    private val titles: Map<NoteId, String>

    init {
        val sorted = notes.sortedWith(compareBy({ it.id.path.relativePath.length }, { it.id.path.relativePath }))
        val pathMap = HashMap<String, WikiNote>(sorted.size)
        val suffixMap = mutableMapOf<String, MutableList<WikiNote>>()
        val exactPathMap = HashMap<NotePath, NoteId>(sorted.size)
        for (note in sorted) {
            exactPathMap.getOrPut(note.id.path) { note.id }
            val key = normalizeWikiName(note.id.path.relativePath)
            if (key.isNotEmpty()) {
                pathMap.getOrPut(key) { note }
                val lastSlash = key.lastIndexOf('/')
                var slash = key.indexOf('/')
                while (slash in 0 until lastSlash) {
                    suffixMap.getOrPut(key.substring(slash + 1)) { mutableListOf() }.add(note)
                    slash = key.indexOf('/', slash + 1)
                }
            }
        }
        byPath = pathMap
        bySuffix = suffixMap
        byExactPath = exactPathMap
        byName = sorted.groupBy { baseNameOf(it.id.path) }
        all = sorted
        titles = notes.associate { it.id to it.title }
    }

    private val backlinksByTarget: Map<NoteId, List<Backlink>> by lazy {
        val grouped = mutableMapOf<NoteId, MutableSet<NoteId>>()
        for ((source, targets) in linksByNote) {
            for (target in targets) {
                val resolved = resolve(target, source.path) ?: continue
                if (resolved != source) {
                    grouped.getOrPut(resolved) { linkedSetOf() }.add(source)
                }
            }
        }
        grouped.mapValues { (_, sources) ->
            sources.map { Backlink(id = it, title = displayTitle(it)) }
                .sortedWith(compareBy({ it.title.lowercase() }, { it.id.path.relativePath }))
        }
    }

    private val allLinkables: List<WikiNote> by lazy {
        all.map { WikiNote(it.id, displayTitle(it.id)) }
            .sortedWith(compareBy({ it.title.lowercase() }, { it.id.path.relativePath }))
    }

    fun resolve(target: String, from: NotePath): NoteId? =
        resolveWikiTarget(target, from, all, byPath, byName, bySuffix)

    fun backlinksOf(note: NoteId): List<Backlink> = backlinksByTarget[note].orEmpty()

    fun context(note: NoteId): WikiContext = WikiContext(
        targets = linksByNote[note].orEmpty()
            .mapNotNull { target -> resolve(target, note.path)?.let { normalizeWikiName(target) to it } }
            .toMap(),
        backlinks = backlinksOf(note),
        linkables = allLinkables.filter { it.id != note },
        sourcePath = note.path,
        notes = all,
        byPath = byPath,
        byName = byName,
        bySuffix = bySuffix,
        byExactPath = byExactPath,
    )

    private fun displayTitle(id: NoteId): String =
        titles[id].orEmpty().ifBlank { wikiNameOf(id.path) }

    companion object {
        internal fun baseNameOf(path: NotePath): String =
            normalizeWikiName(path.relativePath.substringAfterLast('/'))
    }
}

private fun resolveWikiTarget(
    target: String,
    from: NotePath,
    sortedNotes: List<WikiNote>,
    byPath: Map<String, WikiNote>? = null,
    byName: Map<String, List<WikiNote>>? = null,
    bySuffix: Map<String, List<WikiNote>>? = null,
): NoteId? {
    val key = normalizeWikiName(target)
    if (key.isEmpty()) return null
    if ('/' in key) {
        if (byPath != null) {
            byPath[key]?.let { return it.id }
        } else {
            sortedNotes.firstOrNull { normalizeWikiName(it.id.path.relativePath) == key }?.let { return it.id }
        }
    }

    val candidates = if ('/' in key) {
        if (bySuffix != null) {
            bySuffix[key].orEmpty()
        } else {
            val suffix = "/$key"
            sortedNotes.filter { normalizeWikiName(it.id.path.relativePath).endsWith(suffix) }
        }
    } else if (byName != null) {
        byName[key].orEmpty()
    } else {
        sortedNotes.filter { WikiGraph.baseNameOf(it.id.path) == key }
    }
    if (candidates.isEmpty()) return null

    val sourceFolder = from.relativePath.substringBeforeLast('/', missingDelimiterValue = "")
    return (
            candidates.firstOrNull {
                it.id.path.relativePath.substringBeforeLast('/', missingDelimiterValue = "") == sourceFolder
            } ?: candidates.first()
            ).id
}

private fun normalizeWikiName(raw: String): String {
    val slashed = raw.trim().replace('\\', '/')
    val withoutSuffix = if (slashed.endsWith(".md", ignoreCase = true)) slashed.dropLast(3) else slashed
    return withoutSuffix.trim('/').lowercase()
}

fun wikiPathOf(path: NotePath): String =
    path.relativePath.replace('\\', '/').removeMarkdownSuffix()

fun wikiNameOf(path: NotePath): String = wikiPathOf(path).substringAfterLast('/')
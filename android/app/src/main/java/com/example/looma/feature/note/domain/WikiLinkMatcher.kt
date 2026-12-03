package com.example.looma.feature.note.domain

import com.example.looma.core.model.wiki.WikiNote
import com.example.looma.core.model.wiki.wikiNameOf
import com.example.looma.core.model.wiki.wikiPathOf
import java.util.Locale

/**
 * 双链（WikiLink）匹配与引用生成工具
 */
object WikiLinkMatcher {

    private const val MAX_MATCHES = 6

    fun filterCandidates(candidates: List<WikiNote>, query: String): List<WikiNote> {
        val needle = query.trim()
        if (needle.isEmpty()) return candidates.take(MAX_MATCHES)
        return candidates
            .asSequence()
            .mapNotNull { note ->
                val rank = when {
                    note.title.startsWith(needle, ignoreCase = true) -> 0
                    note.title.contains(needle, ignoreCase = true) -> 1
                    wikiPathOf(note.id.path).contains(needle, ignoreCase = true) -> 2
                    else -> return@mapNotNull null
                }
                Triple(note, rank, note.title.lowercase(Locale.ROOT))
            }
            .sortedWith(
                compareBy<Triple<WikiNote, Int, String>> { it.second }
                    .thenBy { it.third },
            )
            .take(MAX_MATCHES)
            .map { it.first }
            .toList()
    }

    fun referenceFor(note: WikiNote, all: List<WikiNote>): String {
        val base = wikiNameOf(note.id.path)
        val duplicated = all.count { wikiNameOf(it.id.path).equals(base, ignoreCase = true) } > 1
        val rawTarget = if (duplicated) wikiPathOf(note.id.path) else base
        val target = escapeTarget(rawTarget)
        val alias = sanitizeAlias(note.title)
        return if (alias.isNotEmpty() && !alias.equals(rawTarget, ignoreCase = true)) {
            "$target|$alias"
        } else {
            target
        }
    }

    private fun escapeTarget(target: String): String = buildString(target.length) {
        for (ch in target) {
            if (ch == '#' || ch == '^') append('\\')
            append(ch)
        }
    }

    private fun sanitizeAlias(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '|', '[', ']', '\n', '\r' -> append(' ')
                else -> append(ch)
            }
        }
    }.trim()
}

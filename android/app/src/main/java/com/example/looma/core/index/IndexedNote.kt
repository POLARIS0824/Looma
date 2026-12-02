package com.example.looma.core.index

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.model.wiki.LocalNoteLink
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.extractNoteTitle
import com.example.looma.core.note.resolveCover
import com.example.looma.domain.markdown.InlineTagSpan
import com.example.looma.domain.markdown.MarkdownIndex
import com.example.looma.domain.markdown.findInlineTags
import com.example.looma.domain.markdown.forEachLineRange
import java.io.File
import java.time.Instant

internal data class IndexedNote(
    val id: NoteId,
    val title: String,
    val snippet: String,
    val coverPath: String?,
    val modifiedAt: Instant,
    val fingerprint: FileFingerprint,
    val tags: List<String>,
    val links: List<String>,
)

internal fun buildIndexedNote(
    vault: Vault,
    path: NotePath,
    text: String,
    fingerprint: FileFingerprint,
): IndexedNote {
    val fallbackTitle = path.relativePath.substringAfterLast('/').removeMarkdownSuffix()
    val ast = MarkdownIndex.extractMetadata(text, forIndex = true)
    val title = extractNoteTitle(text, fallbackTitle, ast)
    val root = File(vault.rootPath)
    val noteFile = File(root, path.relativePath)
    val links = ast.indexedLinks.map { it.target } +
        ast.inlineDestinations.mapNotNull { link ->
            LocalNoteLink.resolve(path, link.target)?.relativePath
        }
    return IndexedNote(
        id = NoteId(vault.id, path),
        title = title,
        snippet = markdownSnippetOf(text, title, ast.bodyStart),
        coverPath = resolveCover(root, noteFile, ast.imageReferences),
        modifiedAt = Instant.ofEpochMilli(fingerprint.modifiedAtMillis),
        fingerprint = fingerprint,
        tags = ast.tags.toList(),
        links = links,
    )
}

private const val CARD_MARKDOWN_CHARS = 300
private const val SNIPPET_SCAN_MULTIPLIER = 3

private fun markdownSnippetOf(
    source: String,
    title: String,
    bodyStart: Int,
    maxChars: Int = CARD_MARKDOWN_CHARS,
): String {
    val contentStart = findSnippetStart(source, bodyStart, title)
    if (contentStart >= source.length) return ""

    val windowLimit = (contentStart + maxChars * SNIPPET_SCAN_MULTIPLIER).coerceAtMost(source.length)
    val windowEnd = if (windowLimit < source.length) {
        val nextBreak = source.indexOf('\n', windowLimit)
        if (nextBreak != -1 && nextBreak - windowLimit <= 256) nextBreak else windowLimit
    } else {
        windowLimit
    }

    val cleaned = source.substring(contentStart, windowEnd)
        .withoutInlineTags()
        .trimBlankLines()

    if (cleaned.length <= maxChars) return cleaned
    val clipped = cleaned.take(maxChars)
    val lastLineBreak = clipped.lastIndexOf('\n')
    return if (lastLineBreak > maxChars / 2) {
        clipped.substring(0, lastLineBreak).trimEnd()
    } else {
        clipped.trimEnd()
    }
}

private fun findSnippetStart(source: String, bodyStart: Int, title: String): Int {
    val trimmedTitle = title.trim()
    var skippedTitle = false
    var result = source.length
    forEachLineRange(source, bodyStart) { start, end, _ ->
        if (source.isRangeBlank(start, end)) return@forEachLineRange true
        if (!skippedTitle && end - start >= 2 && source.startsWith("# ", start)) {
            if (source.substring(start + 2, end).trim() == trimmedTitle) {
                skippedTitle = true
                return@forEachLineRange true
            }
        }
        result = start
        false
    }
    return result
}

private fun String.isRangeBlank(start: Int, endExclusive: Int): Boolean {
    for (i in start until endExclusive) {
        if (!this[i].isWhitespace()) return false
    }
    return true
}

private fun String.trimBlankLines(): String =
    lines()
        .dropWhile { it.isBlank() }
        .dropLastWhile { it.isBlank() }
        .joinToString("\n")
        .trimEnd()

private fun String.withoutInlineTags(): String {
    if ('#' !in this) return this
    val excluded = MarkdownIndex.excludedTagRanges(this)
    val spans = findInlineTags(this, excluded)
    if (spans.isEmpty()) return this

    val spansByLine = ArrayList<MutableList<InlineTagSpan>>()
    val lines = split('\n')
    var lineOffset = 0
    var spanIndex = 0
    for (line in lines) {
        val lineEnd = lineOffset + line.length
        val lineSpans = mutableListOf<InlineTagSpan>()
        while (spanIndex < spans.size && spans[spanIndex].range.last < lineEnd) {
            if (spans[spanIndex].range.first >= lineOffset) {
                val localStart = spans[spanIndex].range.first - lineOffset
                val localEnd = spans[spanIndex].range.last - lineOffset
                lineSpans += InlineTagSpan(localStart..localEnd, spans[spanIndex].tag)
            }
            spanIndex++
        }
        spansByLine += lineSpans
        lineOffset = lineEnd + 1
    }

    return lines.mapIndexedNotNull { index, line ->
        val lineSpans = spansByLine[index]
        if (lineSpans.isEmpty()) return@mapIndexedNotNull line
        val sb = StringBuilder(line)
        for (span in lineSpans.sortedByDescending { it.range.first }) {
            val start = span.range.first
            val end = span.range.last
            val removeStart = if (
                start > 0 &&
                sb[start - 1] == ' ' &&
                (end + 1 == sb.length || sb[end + 1] == ' ')
            ) {
                start - 1
            } else {
                start
            }
            val removeEndExclusive = if (
                removeStart == 0 &&
                end + 1 < sb.length &&
                sb[end + 1] == ' '
            ) {
                end + 2
            } else {
                end + 1
            }
            sb.delete(removeStart, removeEndExclusive)
        }
        val cleaned = sb.toString()
        if (cleaned.isBlank() && line.isNotBlank()) null else cleaned
    }.joinToString("\n")
}

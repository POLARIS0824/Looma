package com.example.looma.core.note

import com.example.looma.domain.markdown.MarkdownAstMetadata
import com.example.looma.domain.markdown.MarkdownIndex
import com.example.looma.domain.markdown.forEachLineRange

internal data class CheckboxCounts(val done: Int, val total: Int)

internal fun extractNoteTitle(
    text: String,
    fallback: String,
    ast: MarkdownAstMetadata = MarkdownIndex.extractMetadata(text),
): String {
    val body = text.substring(ast.bodyStart)
    var rangeIndex = 0
    var heading: String? = null
    forEachLineRange(body, 0) { start, end, _ ->
        while (rangeIndex < ast.blockCodeRanges.size && ast.blockCodeRanges[rangeIndex].last < start) {
            rangeIndex++
        }
        val lineEnd = if (end > start) end - 1 else start
        val insideCode = rangeIndex < ast.blockCodeRanges.size &&
            ast.blockCodeRanges[rangeIndex].let { range ->
                if (start == end) start in range else range.first <= lineEnd && range.last >= start
            }
        if (!insideCode) {
            val line = body.substring(start, end)
            if (line.startsWith("# ")) {
                val candidate = line.removePrefix("# ").trim()
                if (candidate.isNotBlank()) {
                    heading = candidate
                    return@forEachLineRange false
                }
            }
        }
        true
    }
    return heading ?: fallback
}

internal fun countCheckboxes(text: String): CheckboxCounts {
    val checkboxes = MarkdownIndex.index(text, "").checkboxes
    var done = 0
    var total = 0
    for (box in checkboxes) {
        var cursor = box.range.last + 1
        var hasText = false
        while (cursor < text.length && text[cursor] != '\n' && text[cursor] != '\r') {
            if (!text[cursor].isWhitespace()) {
                hasText = true
                break
            }
            cursor++
        }
        if (hasText) {
            total++
            if (box.checked) done++
        }
    }
    return CheckboxCounts(done = done, total = total)
}

internal fun countNoteWords(text: String): Int {
    var count = 0
    var inLatinToken = false
    for (character in text) {
        if (character.isCjk()) {
            count++
            inLatinToken = false
            continue
        }
        if (character.isWhitespace()) {
            inLatinToken = false
            continue
        }
        if (!inLatinToken) {
            count++
            inLatinToken = true
        }
    }
    return count
}

internal fun countNoteCharacters(text: String): Int = text.count { !it.isWhitespace() }

private fun Char.isCjk(): Boolean =
    this in '\u4E00'..'\u9FFF' ||
        this in '\u3400'..'\u4DBF' ||
        this in '\u3040'..'\u30FF' ||
        this in '\uAC00'..'\uD7AF'

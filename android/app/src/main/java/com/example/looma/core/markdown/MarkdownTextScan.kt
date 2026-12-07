package com.example.looma.core.markdown

// 提供纯文本扫描的基础工具，包含零分配的逐行遍历和正文行内 #tag 提取

data class InlineTagSpan(
    val range: IntRange,
    val tag: String,
)

inline fun forEachLineRange(
    text: String,
    startOffset: Int,
    visit: (start: Int, end: Int, next: Int) -> Boolean,
) {
    var start = startOffset
    while (start < text.length) {
        var end = start
        while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
        val next = when {
            end == text.length -> end
            text[end] == '\r' && end + 1 < text.length && text[end + 1] == '\n' -> end + 2
            else -> end + 1
        }
        if (!visit(start, end, next)) return
        start = next
    }
}

fun findInlineTags(body: String, sortedExcludedRanges: List<IntRange>): List<InlineTagSpan> = buildList {
    val exclusions = sortedExcludedRanges.iterator()
    var excluded = if (exclusions.hasNext()) exclusions.next() else null
    for (match in INLINE_TAG_REGEX.findAll(body)) {
        val range = match.range
        val start = range.first
        if (start > 0 && !body[start - 1].isWhitespace()) continue

        while (excluded != null && excluded.last < start) {
            excluded = if (exclusions.hasNext()) exclusions.next() else null
        }
        if (excluded != null && excluded.first <= range.last) continue

        val tag = match.groupValues[1]
        if (isValidTag(tag)) add(InlineTagSpan(range, tag))
    }
}

internal fun isValidTag(raw: String): Boolean {
    if (raw.isEmpty() || raw.startsWith('/') || raw.endsWith('/') || "//" in raw) return false
    var hasNonDigit = false
    for (ch in raw) {
        val type = Character.getType(ch)
        val valid = Character.isLetter(ch) ||
            Character.isDigit(ch) ||
            ch == '_' ||
            ch == '-' ||
            ch == '/' ||
            type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
        if (!valid) return false
        if (!Character.isDigit(ch)) hasNonDigit = true
    }
    return hasNonDigit
}

private val INLINE_TAG_REGEX = Regex("""#([\p{L}\p{M}\p{N}_/-]+)""")

package com.example.looma.core.markdown

// 识别 [[target#heading|alias]] 与 ![[...]] 形式的 Wiki 链接，
// 并支持重命名/移动文件后的批量链接改写

data class MarkdownLinkSpan(
    val range: IntRange,
    val targetRange: IntRange,
    val target: String,
    val heading: String?,
    val alias: String?,
    val embedded: Boolean,
) {
    internal fun shift(base: Int): MarkdownLinkSpan = copy(
        range = (range.first + base)..(range.last + base),
        targetRange = (targetRange.first + base)..(targetRange.last + base),
    )
}

object WikiLinks {

    fun occurrences(
        text: String,
        base: Int = 0,
        excluded: List<IntRange> = emptyList(),
    ): List<MarkdownLinkSpan> {
        if ("[[" !in text) return emptyList()
        val sortedExcluded = ensureSorted(excluded)
        var excludedIndex = 0
        return buildList {
            for (match in WIKI_REFERENCE.findAll(text)) {
                val range = match.range
                while (excludedIndex < sortedExcluded.size && sortedExcluded[excludedIndex].last < range.first) {
                    excludedIndex++
                }
                if (excludedIndex < sortedExcluded.size && sortedExcluded[excludedIndex].first <= range.last) {
                    continue
                }
                val inner = match.groupValues[2]
                val innerStart = range.first + match.groupValues[1].length + WIKI_OPEN.length
                spanOf(inner, range, innerStart, base, embedded = match.groupValues[1].isNotEmpty())?.let(::add)
            }
        }
    }

    fun retarget(
        source: String,
        spans: List<MarkdownLinkSpan>,
        retarget: (MarkdownLinkSpan) -> String?,
    ): String? {
        if (spans.isEmpty()) return null
        val sorted = spans.sortedBy { it.targetRange.first }
        var sb: StringBuilder? = null
        var cursor = 0
        for (span in sorted) {
            val start = span.targetRange.first
            val end = span.targetRange.last + 1
            if (start < cursor) continue
            val replacement = retarget(span) ?: continue
            if (replacement.length == end - start && source.regionMatches(start, replacement, 0, replacement.length)) {
                continue
            }
            val out = sb ?: StringBuilder(source.length).also { sb = it }
            out.append(source, cursor, start)
            out.append(replacement)
            cursor = end
        }
        val out = sb ?: return null
        out.append(source, cursor, source.length)
        return out.toString()
    }

    internal fun imageSpan(text: String, start: Int, end: Int, base: Int): MarkdownLinkSpan? =
        spanOf(text.substring(start + 3, end - 2), start until end, start + 3, base, embedded = true)

    private fun spanOf(inner: String, range: IntRange, innerStart: Int, base: Int, embedded: Boolean): MarkdownLinkSpan? {
        val targetPart = inner.substringBefore(ALIAS_MARKER).substringBefore(HEADING_MARKER)

        val leading = targetPart.indexOfFirst { !it.isWhitespace() }
        val target = targetPart.trim()
        if (target.isEmpty()) return null

        val targetStart = innerStart + leading + base
        return MarkdownLinkSpan(
            range = (range.first + base) until (range.last + 1 + base),
            targetRange = targetStart until (targetStart + target.length),
            target = target,
            heading = inner.substringBefore(ALIAS_MARKER).substringAfter(HEADING_MARKER, "")
                .trim().takeIf { it.isNotEmpty() },
            alias = inner.substringAfter(ALIAS_MARKER, "").trim().takeIf { it.isNotEmpty() },
            embedded = embedded,
        )
    }

    private fun ensureSorted(ranges: List<IntRange>): List<IntRange> {
        for (i in 1 until ranges.size) {
            if (ranges[i].first < ranges[i - 1].first) {
                return ranges.sortedBy { it.first }
            }
        }
        return ranges
    }

    private const val WIKI_OPEN = "[["
    private const val ALIAS_MARKER = '|'
    private const val HEADING_MARKER = '#'
    private val WIKI_REFERENCE = Regex("""(!?)\[\[([^\]\n]+)]]""")
}

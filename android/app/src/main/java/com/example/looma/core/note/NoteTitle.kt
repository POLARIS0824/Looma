package com.example.looma.core.note

import com.example.looma.domain.markdown.MarkdownAstMetadata
import com.example.looma.domain.markdown.MarkdownIndex
import com.example.looma.domain.markdown.forEachLineRange

/**
 * 标题提取：按统一规则从 Markdown 原文抽出首个代码块外的 # 标题
 */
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
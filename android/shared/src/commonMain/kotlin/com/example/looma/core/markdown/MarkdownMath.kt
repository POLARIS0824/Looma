package com.example.looma.core.markdown

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes

// 提取数学公式区间用于索引排除/渲染，并处理块级公式 $$...$$ 内部空行被 Markdown 切分成多段的问题

data class MathSpan(
    val range: IntRange,
    val latex: String,
    val display: Boolean,
    val block: Boolean,
)

fun collectMathSpans(body: String, tree: ASTNode): List<MathSpan> {
    if ('$' !in body) return emptyList()
    val spans = mutableListOf<MathSpan>()
    fun visit(node: ASTNode) {
        when (node.type) {
            GFMElementTypes.INLINE_MATH -> {
                val span = mathSpan(body, node, display = false, block = false)
                if (!looksLikeCurrency(span.latex)) spans += span
            }

            GFMElementTypes.BLOCK_MATH -> spans += mathSpan(body, node, display = true, block = isStandalone(node))
            else -> node.children.forEach(::visit)
        }
    }
    visit(tree)
    return spans
}

private fun mathSpan(body: String, node: ASTNode, display: Boolean, block: Boolean): MathSpan {
    val delimiter = if (display) "$$" else "$"
    val source = body.substring(node.startOffset, node.endOffset)
    val latex = if (
        source.length > delimiter.length * 2 &&
        source.startsWith(delimiter) &&
        source.endsWith(delimiter)
    ) {
        source.substring(delimiter.length, source.length - delimiter.length)
    } else {
        source
    }.replace(PRESERVED_BREAK.toString(), "")
    return MathSpan(node.startOffset until node.endOffset, latex, display, block)
}

private fun isStandalone(node: ASTNode): Boolean {
    val parent = node.parent ?: return false
    if (parent.type != MarkdownElementTypes.PARAGRAPH) return false
    return parent.children.all { child ->
        child === node || child.type == MarkdownTokenTypes.WHITE_SPACE || child.type == MarkdownTokenTypes.EOL
    }
}

fun preserveDisplayMathParagraphs(body: String, tree: ASTNode): String {
    if ("$$" !in body) return body
    val codeRanges = mutableListOf<IntRange>()
    collectCodeRanges(tree, codeRanges)
    val ranges = displayMathRanges(body, codeRanges)
    if (ranges.isEmpty()) return body
    val chars = body.toCharArray()
    var changed = false
    ranges.forEach { range ->
        var lineStart = range.first
        for (index in range) {
            if (chars[index] != '\n') continue
            val lineEnd = if (index > lineStart && chars[index - 1] == '\r') index - 1 else index
            val blank = (lineStart until lineEnd).all { chars[it] == ' ' || chars[it] == '\t' }
            if (blank) {
                if (index > lineStart) {
                    chars[lineStart] = PRESERVED_BREAK
                } else {
                    chars[index] = PRESERVED_BREAK
                }
                changed = true
            }
            if (chars[index] == '\n') lineStart = index + 1
        }
    }
    return if (changed) String(chars) else body
}

private fun collectCodeRanges(node: ASTNode, out: MutableList<IntRange>) {
    when (node.type) {
        MarkdownElementTypes.CODE_SPAN,
        MarkdownElementTypes.CODE_FENCE,
        MarkdownElementTypes.CODE_BLOCK,
        -> out += node.startOffset until node.endOffset

        else -> node.children.forEach { collectCodeRanges(it, out) }
    }
}

private fun displayMathRanges(body: String, codeRanges: List<IntRange>): List<IntRange> {
    val ranges = mutableListOf<IntRange>()
    var codeIndex = 0
    fun advancePastCode(pos: Int): Int {
        var cursor = pos
        while (codeIndex < codeRanges.size && codeRanges[codeIndex].last < cursor) codeIndex++
        if (codeIndex < codeRanges.size && cursor in codeRanges[codeIndex]) {
            cursor = codeRanges[codeIndex].last + 1
        }
        return cursor
    }

    var index = 0
    while (index < body.length - 1) {
        val next = advancePastCode(index)
        if (next != index) {
            index = next
            continue
        }
        if (body[index] == '$' && body[index + 1] == '$' && !isEscaped(body, index)) {
            var close = index + 2
            var found = -1
            while (close < body.length - 1) {
                val afterCode = advancePastCode(close)
                if (afterCode != close) {
                    close = afterCode
                    continue
                }
                if (body[close] == '$' && body[close + 1] == '$' && !isEscaped(body, close)) {
                    found = close
                    break
                }
                close++
            }
            if (found < 0) break
            ranges += index until found + 2
            index = found + 2
            continue
        }
        index++
    }
    return ranges
}

private fun isEscaped(text: String, index: Int): Boolean {
    var backslashes = 0
    var cursor = index - 1
    while (cursor >= 0 && text[cursor] == '\\') {
        backslashes++
        cursor--
    }
    return backslashes % 2 == 1
}

internal fun looksLikeCurrency(content: String): Boolean {
    val trimmed = content.trim()
    if (trimmed.isEmpty() || !trimmed[0].isDigit()) return false
    if (trimmed.any { it in MATH_OPERATORS }) return false
    return trimmed.any { it.isWhitespace() }
}

private const val MATH_OPERATORS = "\\^_{}=+-*/()[]<>|"
private const val PRESERVED_BREAK = '\u200B'

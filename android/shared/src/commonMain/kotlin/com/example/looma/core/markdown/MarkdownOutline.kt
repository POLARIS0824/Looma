package com.example.looma.core.markdown

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.MarkdownParser

// 从笔记中提取标题大纲

data class OutlineHeading(val title: String, val level: Int, val start: Int)

object MarkdownOutline {
    fun headings(
        source: String,
        bodyStart: Int? = null,
        tree: ASTNode? = null,
    ): List<OutlineHeading> {
        val base = bodyStart ?: frontmatterEnd(source)
        val crlf = source.indexOf("\r\n", base) >= 0
        val lineEnds = if (crlf) {
            val offsets = mutableListOf<Int>()
            var at = source.indexOf("\r\n", base)
            while (at >= 0) {
                offsets += at - base - offsets.size + 1
                at = source.indexOf("\r\n", at + 2)
            }
            offsets.toIntArray()
        } else intArrayOf()
        fun offset(position: Int): Int {
            val found = lineEnds.binarySearch(position)
            return base + position + if (found >= 0) found + 1 else found.inv()
        }
        val parsed = try {
            tree?.takeUnless { crlf } ?: run {
                val body = source.substring(base)
                MarkdownParser(LoomaMarkdownFlavour, cancellationToken = CancellationToken.NonCancellable)
                    .buildMarkdownTreeFromString(
                        (if (crlf) body.replace("\r\n", "\n") else body) as CharSequence,
                    )
            }
        } catch (_: StackOverflowError) {
            return emptyList()
        }
        val headings = mutableListOf<OutlineHeading>()
        fun visit(node: ASTNode) {
            if (node.endOffset <= node.startOffset) return
            if (node.type in CONTAINERS) {
                node.children.forEach(::visit)
                return
            }
            heading(node, source, ::offset)?.let(headings::add)
        }
        parsed.children.forEach(::visit)
        return headings
    }

    private val CONTAINERS = setOf(
        MarkdownElementTypes.ORDERED_LIST,
        MarkdownElementTypes.UNORDERED_LIST,
        MarkdownElementTypes.LIST_ITEM,
        MarkdownElementTypes.BLOCK_QUOTE,
    )

    private fun heading(node: ASTNode, source: String, offset: (Int) -> Int): OutlineHeading? {
        val level = when (node.type) {
            MarkdownElementTypes.ATX_1, MarkdownElementTypes.SETEXT_1 -> 1
            MarkdownElementTypes.ATX_2, MarkdownElementTypes.SETEXT_2 -> 2
            MarkdownElementTypes.ATX_3 -> 3
            MarkdownElementTypes.ATX_4 -> 4
            MarkdownElementTypes.ATX_5 -> 5
            MarkdownElementTypes.ATX_6 -> 6
            else -> return null
        }
        val title = node.children.firstOrNull {
            it.type == MarkdownTokenTypes.ATX_CONTENT || it.type == MarkdownTokenTypes.SETEXT_CONTENT
        } ?: return null
        return OutlineHeading(
            source.substring(offset(title.startOffset), offset(title.endOffset)).trim(),
            level,
            offset(node.startOffset),
        )
    }
}

package com.example.looma.core.markdown

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.sequentialparsers.RangesListBuilder
import org.intellij.markdown.parser.sequentialparsers.SequentialParser
import org.intellij.markdown.parser.sequentialparsers.SequentialParserManager
import org.intellij.markdown.parser.sequentialparsers.TokensCache
import org.intellij.markdown.parser.sequentialparsers.impl.BacktickParser
import org.intellij.markdown.parser.sequentialparsers.impl.MathParser

/**
 * 在标准 GFM 基础上扩展 Obsidian 图片嵌入 ![[...]] 和 宽松 LaTeX 数学公式 $...$ / $$...$$
 */
object LoomaMarkdownFlavour : GFMFlavourDescriptor() {
    private val cachedParsers: List<SequentialParser> = buildList {
        add(BacktickParser())
        add(WikiImageParser())
        for (parser in super.sequentialParserManager.getParserSequence()) {
            if (parser is BacktickParser) continue
            add(parser)
            if (parser is MathParser) add(PermissiveMathParser())
        }
    }

    override val sequentialParserManager = object : SequentialParserManager() {
        override fun getParserSequence(): List<SequentialParser> = cachedParsers
    }
}

private class WikiImageParser : SequentialParser {
    override fun parse(tokens: TokensCache, rangesToGlue: List<IntRange>): SequentialParser.ParsingResult {
        val result = SequentialParser.ParsingResultBuilder()
        val remaining = RangesListBuilder()
        val text = tokens.originalText
        for (range in rangesToGlue) {
            var index = range.first
            while (index <= range.last) {
                val start = tokens.Iterator(index).start
                val opening = start + 3 <= text.length && text.regionMatches(start, "![[", 0, 3)
                var escape = start - 1
                while (escape >= 0 && text[escape] == '\\') escape--
                if (!opening || (start - escape - 1) % 2 != 0) {
                    remaining.put(index++)
                    continue
                }
                val close = text.indexOf("]]", start + 3)
                val end = close + 2
                var after = index
                while (after <= range.last && tokens.Iterator(after).end < end) after++
                val complete = close >= 0 && after <= range.last && tokens.Iterator(after).end == end
                val targetEnd = if (close >= 0) text.indexOf('|', start + 3).takeIf { it in (start + 3) until close } ?: close else -1
                var firstTarget = index
                while (firstTarget <= range.last && tokens.Iterator(firstTarget).start < start + 3) firstTarget++
                var afterTarget = firstTarget
                while (afterTarget <= range.last && tokens.Iterator(afterTarget).start < targetEnd) afterTarget++
                val valid = complete && firstTarget < afterTarget &&
                    text.subSequence(start, close).none { it == '\n' || it == '\r' } &&
                    text.subSequence(start + 3, targetEnd).isNotBlank()
                if (!valid) {
                    remaining.put(index++)
                    continue
                }
                result.withNode(SequentialParser.Node(index..after + 1, MarkdownElementTypes.IMAGE))
                result.withNode(SequentialParser.Node(firstTarget..afterTarget, MarkdownElementTypes.LINK_DESTINATION))
                index = after + 1
            }
        }
        return result.withFurtherProcessing(remaining.get())
    }
}

private class PermissiveMathParser : SequentialParser {
    override fun parse(tokens: TokensCache, rangesToGlue: List<IntRange>): SequentialParser.ParsingResult {
        val result = SequentialParser.ParsingResultBuilder()
        val remaining = RangesListBuilder()
        val text = tokens.originalText

        for (range in rangesToGlue) {
            var unclosedSingle = false
            var unclosedDouble = false
            var index = range.first
            while (index <= range.last) {
                val opening = tokens.Iterator(index)
                if (opening.type != GFMTokenTypes.DOLLAR) {
                    remaining.put(index++)
                    continue
                }
                val length = opening.length
                if ((length == 1 && unclosedSingle) || (length == 2 && unclosedDouble)) {
                    remaining.put(index++)
                    continue
                }
                val closingIndex = findClosing(tokens, index, range.last, length)
                if (closingIndex == null) {
                    if (length == 1) unclosedSingle = true
                    else if (length == 2) unclosedDouble = true
                    remaining.put(index++)
                    continue
                }
                val block = length > 1
                val content = text.subSequence(opening.end, tokens.Iterator(closingIndex).start).toString()
                if (!isMathContent(content, block)) {
                    remaining.put(index++)
                    continue
                }
                val type = if (block) GFMElementTypes.BLOCK_MATH else GFMElementTypes.INLINE_MATH
                result.withNode(SequentialParser.Node(index..closingIndex + 1, type))
                index = closingIndex + 1
            }
        }
        return result.withFurtherProcessing(remaining.get())
    }

    private fun findClosing(tokens: TokensCache, openingIndex: Int, lastIndex: Int, length: Int): Int? {
        for (index in openingIndex + 1..lastIndex) {
            val token = tokens.Iterator(index)
            if (token.type == GFMTokenTypes.DOLLAR && token.length == length) return index
        }
        return null
    }

    private fun isMathContent(content: String, block: Boolean): Boolean {
        if (content.isBlank()) return false
        if (block) return true
        if (content.any { it == '\n' || it == '\r' }) return false
        return !looksLikeCurrency(content)
    }
}

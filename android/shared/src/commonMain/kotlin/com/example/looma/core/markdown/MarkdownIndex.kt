package com.example.looma.core.markdown

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.LinkMap
import org.intellij.markdown.parser.MarkdownParser

// core/markdown 对外的主门面，负责单次解析提取阅读索引、链接集合、全量元数据与复选框状态

data class MarkdownCheckbox(
    val range: IntRange,
    val checked: Boolean,
) {
    companion object {
        const val MARKER_LENGTH = 3
        const val UNCHECKED = "[ ]"
        const val CHECKED = "[x]"
    }
}

data class MarkdownReadingIndex(
    val bodyStart: Int,
    val heading: String?,
    val checkboxes: List<MarkdownCheckbox>,
)

data class MarkdownMetadata(
    val bodyStart: Int,
    val tags: Set<String>,
    val imageReferences: List<String>,
    val blockCodeRanges: List<IntRange>,
    val wikiLinks: List<MarkdownLinkSpan> = emptyList(),
    val markdownLinks: List<MarkdownLinkSpan> = emptyList(),
    val inlineTagSpans: List<InlineTagSpan> = emptyList(),
)

data class MarkdownLinks(
    val wikiLinks: List<MarkdownLinkSpan>,
    val wikiImages: List<MarkdownLinkSpan>,
    val markdownImages: List<MarkdownLinkSpan>,
    val markdownLinks: List<MarkdownLinkSpan>,
)

object MarkdownIndex {

    fun forReading(body: String, bodyStart: Int, tree: ASTNode): MarkdownReadingIndex {
        val facts = ReadingFacts()
        walkReading(tree, body, bodyStart, facts)
        return MarkdownReadingIndex(bodyStart, facts.heading?.takeIf { it.isNotBlank() }, facts.checkboxes)
    }

    fun checkboxes(source: String): List<MarkdownCheckbox> {
        val bodyStart = frontmatterEnd(source)
        val body = source.substring(bodyStart)
        val tree = parseTree(body)
        val facts = ReadingFacts()
        walkReading(tree, body, bodyStart, facts)
        return facts.checkboxes
    }

    fun wikiLinks(source: String): List<MarkdownLinkSpan> {
        val bodyStart = frontmatterEnd(source)
        val body = source.substring(bodyStart)
        if ("[[" !in body) return emptyList()
        val tree = parseTree(body)
        val codeRanges = mutableListOf<IntRange>()
        collectCodeRanges(tree, codeRanges)
        return WikiLinks.occurrences(body, bodyStart, codeRanges)
    }

    fun extractLinks(source: String, includeImages: Boolean): MarkdownLinks {
        val base = frontmatterEnd(source)
        val body = source.substring(base)
        val hasWiki = "[[" in body
        val hasWikiImages = includeImages && "![[" in body
        val hasMarkdownImages = includeImages && "![" in body
        val hasNoteLinks = "](" in body
        if (!hasWiki && !hasWikiImages && !hasMarkdownImages && !hasNoteLinks) {
            return MarkdownLinks(emptyList(), emptyList(), emptyList(), emptyList())
        }
        val tree = parseTree(body)
        val codeRanges = mutableListOf<IntRange>()
        val wikiImages = mutableListOf<MarkdownLinkSpan>()
        val markdownImages = linkedMapOf<Int, MarkdownLinkSpan>()
        val noteLinks = mutableListOf<MarkdownLinkSpan>()
        val linkMap = lazy(LazyThreadSafetyMode.NONE) { LinkMap.buildLinkMap(tree, body) }

        fun visit(node: ASTNode) {
            when (node.type) {
                MarkdownElementTypes.CODE_FENCE,
                MarkdownElementTypes.CODE_BLOCK,
                MarkdownElementTypes.CODE_SPAN,
                -> {
                    codeRanges += node.startOffset until node.endOffset
                    return
                }

                MarkdownElementTypes.IMAGE -> {
                    val isWikiEmbed = body.startsWith("![[", node.startOffset)
                    if (isWikiEmbed) {
                        if (hasWikiImages) {
                            WikiLinks.imageSpan(body, node.startOffset, node.endOffset, base)?.let(wikiImages::add)
                        }
                    } else if (hasMarkdownImages) {
                        val destination = imageDestinationNode(node, body, linkMap)
                        if (destination != null) {
                            val range = base + destination.startOffset until base + destination.endOffset
                            val target = unescapeMarkdownDestination(destination.getTextInNode(body).toString())
                            markdownImages[range.first] = MarkdownLinkSpan(range, range, target, null, null, true)
                        }
                    }
                    return
                }

                MarkdownElementTypes.INLINE_LINK -> {
                    if (hasNoteLinks) {
                        node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }?.let { dest ->
                            val target = unescapeMarkdownDestination(dest.getTextInNode(body).toString())
                            val range = base + dest.startOffset until base + dest.endOffset
                            noteLinks += MarkdownLinkSpan(range, range, target, null, null, false)
                        }
                    }
                    return
                }
            }
            node.children.forEach(::visit)
        }

        visit(tree)
        val wikiLinks = if (hasWiki) WikiLinks.occurrences(body, base, codeRanges) else emptyList()
        return MarkdownLinks(
            wikiLinks = wikiLinks,
            wikiImages = wikiImages,
            markdownImages = markdownImages.values.toList(),
            markdownLinks = noteLinks,
        )
    }

    fun extractMetadata(source: String, includeLinks: Boolean = false): MarkdownMetadata {
        val span = frontmatterSpan(source)
        val body = source.substring(span.bodyStart)
        val tree = parseTree(body)
        val codeRanges = mutableListOf<IntRange>()
        val blockCodeRanges = mutableListOf<IntRange>()
        val excludedRanges = mutableListOf<IntRange>()
        val imageReferences = mutableListOf<String>()
        val markdownLinks = if (includeLinks && "](" in body) mutableListOf<MarkdownLinkSpan>() else null
        val linkMap = lazy(LazyThreadSafetyMode.NONE) { LinkMap.buildLinkMap(tree, body) }
        collectBodyFacts(
            node = tree,
            body = body,
            base = span.bodyStart,
            codeRanges = codeRanges,
            blockCodeRanges = blockCodeRanges,
            excludedRanges = excludedRanges,
            imageReferences = imageReferences,
            markdownLinks = markdownLinks,
            linkMap = linkMap,
        )
        blockCodeRanges.sortBy { it.first }

        val rawWikiLinks = if ("[[" in body) WikiLinks.occurrences(body, 0, codeRanges) else emptyList()
        for (link in rawWikiLinks) {
            excludedRanges += link.range
        }
        for (math in collectMathSpans(body, tree)) {
            excludedRanges += math.range
        }
        excludedRanges.sortBy { it.first }

        val fmTags = span.contentRange?.let { range ->
            parseFrontmatterTags(source.subSequence(range.first, range.last + 1))
        }.orEmpty()
        val inlineTagSpans = findInlineTags(body, excludedRanges)
        val wikiLinks = if (includeLinks && rawWikiLinks.isNotEmpty()) {
            val base = span.bodyStart
            if (base == 0) rawWikiLinks else rawWikiLinks.map { it.shift(base) }
        } else {
            emptyList()
        }

        return MarkdownMetadata(
            bodyStart = span.bodyStart,
            tags = fmTags + inlineTagSpans.map { it.tag },
            wikiLinks = wikiLinks,
            markdownLinks = markdownLinks.orEmpty(),
            imageReferences = imageReferences,
            blockCodeRanges = blockCodeRanges,
            inlineTagSpans = inlineTagSpans,
        )
    }

    internal fun excludedTagRanges(body: String): List<IntRange> {
        val tree = parseTree(body)
        val codeRanges = mutableListOf<IntRange>()
        val excludedRanges = mutableListOf<IntRange>()
        collectBodyFacts(
            node = tree,
            body = body,
            base = 0,
            codeRanges = codeRanges,
            blockCodeRanges = null,
            excludedRanges = excludedRanges,
            imageReferences = null,
            markdownLinks = null,
            linkMap = null,
        )
        for (link in WikiLinks.occurrences(body, 0, codeRanges)) {
            excludedRanges += link.range
        }
        for (math in collectMathSpans(body, tree)) {
            excludedRanges += math.range
        }
        excludedRanges.sortBy { it.first }
        return excludedRanges
    }

    private fun parseTree(body: String): ASTNode =
        MarkdownParser(LoomaMarkdownFlavour, cancellationToken = CancellationToken.NonCancellable)
            .buildMarkdownTreeFromString(body as CharSequence)

    private fun collectCodeRanges(node: ASTNode, out: MutableList<IntRange>) {
        when (node.type) {
            MarkdownElementTypes.CODE_FENCE,
            MarkdownElementTypes.CODE_BLOCK,
            MarkdownElementTypes.CODE_SPAN,
            -> {
                out += node.startOffset until node.endOffset
                return
            }
        }
        node.children.forEach { collectCodeRanges(it, out) }
    }

    private fun collectBodyFacts(
        node: ASTNode,
        body: String,
        base: Int,
        codeRanges: MutableList<IntRange>,
        blockCodeRanges: MutableList<IntRange>?,
        excludedRanges: MutableList<IntRange>,
        imageReferences: MutableList<String>?,
        markdownLinks: MutableList<MarkdownLinkSpan>?,
        linkMap: Lazy<LinkMap>?,
    ) {
        when (node.type) {
            MarkdownElementTypes.CODE_FENCE,
            MarkdownElementTypes.CODE_BLOCK,
            -> {
                val range = node.startOffset until node.endOffset
                blockCodeRanges?.add(range)
                codeRanges += range
                excludedRanges += range
                return
            }

            MarkdownElementTypes.CODE_SPAN,
            -> {
                val range = node.startOffset until node.endOffset
                codeRanges += range
                excludedRanges += range
                return
            }

            MarkdownElementTypes.IMAGE -> {
                excludedRanges += node.startOffset until node.endOffset
                if (imageReferences != null && linkMap != null) {
                    imageDestination(node, body, linkMap)?.takeIf { it.isNotEmpty() }?.let(imageReferences::add)
                }
                for (child in node.children) {
                    when (child.type) {
                        MarkdownElementTypes.LINK_TEXT,
                        MarkdownElementTypes.LINK_LABEL,
                        -> collectBodyFacts(child, body, base, codeRanges, blockCodeRanges, excludedRanges, imageReferences, markdownLinks = null, linkMap)

                        MarkdownElementTypes.INLINE_LINK,
                        MarkdownElementTypes.FULL_REFERENCE_LINK,
                        MarkdownElementTypes.SHORT_REFERENCE_LINK,
                        -> collectLinkChildren(child, body, base, codeRanges, blockCodeRanges, excludedRanges, imageReferences, markdownLinks = null, linkMap)
                    }
                }
                return
            }

            MarkdownElementTypes.INLINE_LINK,
            MarkdownElementTypes.FULL_REFERENCE_LINK,
            MarkdownElementTypes.SHORT_REFERENCE_LINK,
            -> {
                excludedRanges += node.startOffset until node.endOffset
                if (markdownLinks != null && node.type == MarkdownElementTypes.INLINE_LINK) {
                    node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }?.let { dest ->
                        val target = unescapeMarkdownDestination(dest.getTextInNode(body).toString())
                        val range = base + dest.startOffset until base + dest.endOffset
                        markdownLinks += MarkdownLinkSpan(range, range, target, null, null, false)
                    }
                }
                collectLinkChildren(node, body, base, codeRanges, blockCodeRanges, excludedRanges, imageReferences, markdownLinks, linkMap)
                return
            }

            MarkdownElementTypes.LINK_DEFINITION,
            MarkdownElementTypes.AUTOLINK,
            GFMTokenTypes.GFM_AUTOLINK,
            MarkdownElementTypes.HTML_BLOCK,
            MarkdownTokenTypes.HTML_TAG,
            -> {
                excludedRanges += node.startOffset until node.endOffset
                return
            }
        }
        node.children.forEach {
            collectBodyFacts(it, body, base, codeRanges, blockCodeRanges, excludedRanges, imageReferences, markdownLinks, linkMap)
        }
    }

    private fun collectLinkChildren(
        linkNode: ASTNode,
        body: String,
        base: Int,
        codeRanges: MutableList<IntRange>,
        blockCodeRanges: MutableList<IntRange>?,
        excludedRanges: MutableList<IntRange>,
        imageReferences: MutableList<String>?,
        markdownLinks: MutableList<MarkdownLinkSpan>?,
        linkMap: Lazy<LinkMap>?,
    ) {
        for (child in linkNode.children) {
            if (child.type == MarkdownElementTypes.LINK_TEXT || child.type == MarkdownElementTypes.LINK_LABEL) {
                collectBodyFacts(child, body, base, codeRanges, blockCodeRanges, excludedRanges, imageReferences, markdownLinks, linkMap)
            }
        }
    }

    private fun imageDestination(imageNode: ASTNode, body: String, linkMap: Lazy<LinkMap>): String? {
        val node = imageDestinationNode(imageNode, body, linkMap) ?: return null
        val raw = node.getTextInNode(body).toString()
        return if (body.startsWith("![[", imageNode.startOffset)) raw.trim() else unescapeMarkdownDestination(raw)
    }

    private fun imageDestinationNode(imageNode: ASTNode, body: String, linkMap: Lazy<LinkMap>): ASTNode? {
        imageNode.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }?.let { dest ->
            return dest
        }
        imageNode.children.firstOrNull { it.type == MarkdownElementTypes.INLINE_LINK }?.let { inline ->
            return inline.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
        }
        val ref = imageNode.children.firstOrNull {
            it.type == MarkdownElementTypes.FULL_REFERENCE_LINK || it.type == MarkdownElementTypes.SHORT_REFERENCE_LINK
        } ?: return null
        val label = ref.children.firstOrNull { it.type == MarkdownElementTypes.LINK_LABEL } ?: return null
        val info = linkMap.value.getLinkInfo(label.getTextInNode(body)) ?: return null
        return info.node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
    }

    private fun unescapeMarkdownDestination(raw: String): String {
        val stripped = raw.trim().removeSurrounding("<", ">")
        if ('\\' !in stripped) return stripped
        val sb = StringBuilder(stripped.length)
        var i = 0
        while (i < stripped.length) {
            val ch = stripped[i]
            if (ch == '\\' && i + 1 < stripped.length && stripped[i + 1] in ASCII_PUNCTUATION) {
                sb.append(stripped[i + 1])
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun walkReading(node: ASTNode, text: String, base: Int, facts: ReadingFacts) {
        when (node.type) {
            MarkdownElementTypes.CODE_FENCE,
            MarkdownElementTypes.CODE_BLOCK,
            MarkdownElementTypes.CODE_SPAN,
            -> return

            MarkdownElementTypes.ATX_1,
            MarkdownElementTypes.SETEXT_1,
            -> if (facts.heading == null) facts.heading = headingText(node, text)

            MarkdownElementTypes.LIST_ITEM -> checkboxIn(node, text, base)?.let(facts.checkboxes::add)
        }
        if (node.type in MarkdownParser.INLINE_CONTENT_TYPES) return
        node.children.forEach { walkReading(it, text, base, facts) }
    }

    private fun headingText(node: ASTNode, text: String): String = node.children
        .firstOrNull { it.type == MarkdownTokenTypes.ATX_CONTENT || it.type == MarkdownTokenTypes.SETEXT_CONTENT }
        ?.getTextInNode(text)
        ?.toString()
        ?.trim()
        .orEmpty()

    private fun checkboxIn(item: ASTNode, text: String, base: Int): MarkdownCheckbox? {
        val marker = item.children.firstOrNull { child ->
            child.endOffset - child.startOffset <= 4 && MARKER.matches(child.getTextInNode(text))
        } ?: return null
        val start = marker.startOffset
        if (start + MarkdownCheckbox.MARKER_LENGTH > text.length) return null
        return MarkdownCheckbox(
            range = (base + start) until (base + start + MarkdownCheckbox.MARKER_LENGTH),
            checked = text.regionMatches(start, MarkdownCheckbox.CHECKED, 0, MarkdownCheckbox.MARKER_LENGTH, ignoreCase = true),
        )
    }

    private class ReadingFacts {
        var heading: String? = null
        val checkboxes = mutableListOf<MarkdownCheckbox>()
    }

    private val MARKER = Regex("""^\[[ xX]]\s*$""")
    private const val ASCII_PUNCTUATION = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
}

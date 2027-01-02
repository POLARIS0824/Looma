package com.example.looma.feature.note.domain

data class TextSelection(val start: Int, val end: Int) {
    val from: Int get() = minOf(start, end)
    val to: Int get() = maxOf(start, end)
}

data class MarkdownEdit(val text: String, val selection: TextSelection)

data class MarkdownReplacement(
    val from: Int,
    val to: Int,
    val replacement: String,
    val selection: TextSelection,
)

enum class MarkdownCommand {
    Bold, Italic, Strikethrough, Highlight, InlineCode, Link,
    Heading1, Heading2, Heading3,
    BulletList, NumberedList, Checklist, Quote,
    CodeBlock, Table, Divider,
}

enum class MarkdownInlineStyle { Bold, Italic, Strikethrough, Highlight, InlineCode }

enum class MarkdownBlockStyle { Paragraph, Heading, BulletList, NumberedList, Checklist, Quote }

data class TextEditRange(
    val start: Int,
    val deletedLength: Int,
    val insertedLength: Int,
)

interface MarkdownTextSource {
    val length: Int
    fun charAt(index: Int): Char
    fun substring(start: Int, end: Int): String
}

interface VersionedMarkdownTextSource : MarkdownTextSource {
    val version: Long
    fun editRangesSince(sinceVersion: Long): List<TextEditRange>?
}

data class MarkdownFormatState(
    val inline: Set<MarkdownInlineStyle> = emptySet(),
    val headingLevel: Int? = null,
    val block: MarkdownBlockStyle = MarkdownBlockStyle.Paragraph,
    val inCodeBlock: Boolean = false,
)

object MarkdownEditing {

    fun apply(command: MarkdownCommand, text: String, selection: TextSelection): MarkdownEdit {
        val edit = replacement(command, text, selection)
        return MarkdownEdit(text.replaceRange(edit.from, edit.to, edit.replacement), edit.selection)
    }

    fun replacement(command: MarkdownCommand, text: CharSequence, selection: TextSelection): MarkdownReplacement {
        val from = selection.from.coerceIn(0, text.length)
        val to = selection.to.coerceIn(0, text.length)
        return when (command) {
            MarkdownCommand.Bold -> toggleInline(text, from, to, MarkdownInlineStyle.Bold)
            MarkdownCommand.Italic -> toggleInline(text, from, to, MarkdownInlineStyle.Italic)
            MarkdownCommand.Strikethrough -> toggleInline(text, from, to, MarkdownInlineStyle.Strikethrough)
            MarkdownCommand.Highlight -> toggleInline(text, from, to, MarkdownInlineStyle.Highlight)
            MarkdownCommand.InlineCode -> toggleInline(text, from, to, MarkdownInlineStyle.InlineCode)
            MarkdownCommand.Link -> applyLink(text, from, to)
            MarkdownCommand.Heading1 -> applyHeading(text, from, to, 1)
            MarkdownCommand.Heading2 -> applyHeading(text, from, to, 2)
            MarkdownCommand.Heading3 -> applyHeading(text, from, to, 3)
            MarkdownCommand.BulletList -> applyList(text, from, to, ListKind.Bullet)
            MarkdownCommand.NumberedList -> applyList(text, from, to, ListKind.Numbered)
            MarkdownCommand.Checklist -> applyList(text, from, to, ListKind.Checklist)
            MarkdownCommand.Quote -> applyQuote(text, from, to)
            MarkdownCommand.CodeBlock -> applyCodeBlock(text, from, to)
            MarkdownCommand.Table -> applyTable(text, from, to)
            MarkdownCommand.Divider -> applyDivider(text, from, to)
        }
    }

    fun formatState(text: CharSequence, selection: TextSelection): MarkdownFormatState =
        formatState(text, selection, FenceIndex())

    fun formatState(text: CharSequence, selection: TextSelection, fences: FenceIndex): MarkdownFormatState {
        if (text.isEmpty()) return MarkdownFormatState()
        val from = selection.from.coerceIn(0, text.length)
        val to = selection.to.coerceIn(0, text.length)
        val lineStart = if (from <= 0) 0 else text.lastIndexOf('\n', from - 1) + 1
        val lineEnd = text.indexOf('\n', from).let { if (it < 0) text.length else it }
        val inCodeBlock = fences.isInside(text, lineEnd)
        val active = if (inCodeBlock || to > lineEnd) {
            emptySet()
        } else {
            val lineSlice = text.subSequence(lineStart, lineEnd).toString()
            val localFrom = from - lineStart
            val localTo = to - lineStart
            spansInLine(lineSlice, 0, lineSlice.length)
                .filter { localFrom >= it.openStart && localTo <= it.closeEnd }
                .mapTo(mutableSetOf()) { it.style }
        }
        return buildFormatState(
            active = active,
            nonBlankLines = nonBlankLines(text, from, to),
            inCodeBlock = inCodeBlock,
        )
    }

    fun formatState(
        source: MarkdownTextSource,
        selection: TextSelection,
        fences: FenceIndex = FenceIndex(),
    ): MarkdownFormatState {
        val totalLength = source.length
        if (totalLength == 0) return MarkdownFormatState()
        val from = selection.from.coerceIn(0, totalLength)
        val to = selection.to.coerceIn(0, totalLength)
        val lineStart = findLineStart(source, from)
        val lineEnd = findLineEnd(source, from)
        val inCodeBlock = fences.isInside(source, lineEnd)
        val singleLineSlice = if (to <= lineEnd) source.substring(lineStart, lineEnd) else null
        val active = if (inCodeBlock || singleLineSlice == null) {
            emptySet()
        } else {
            val localFrom = from - lineStart
            val localTo = to - lineStart
            spansInLine(singleLineSlice, 0, singleLineSlice.length)
                .filter { localFrom >= it.openStart && localTo <= it.closeEnd }
                .mapTo(mutableSetOf()) { it.style }
        }
        val lines = if (singleLineSlice != null) {
            val trimmed = if (singleLineSlice.isNotEmpty() && singleLineSlice.last() == '\r') {
                singleLineSlice.substring(0, singleLineSlice.length - 1)
            } else {
                singleLineSlice
            }
            if (trimmed.isNotBlank()) listOf(trimmed) else emptyList()
        } else {
            nonBlankLines(source, lineStart, from, to)
        }
        return buildFormatState(
            active = active,
            nonBlankLines = lines,
            inCodeBlock = inCodeBlock,
        )
    }

    private fun buildFormatState(
        active: Set<MarkdownInlineStyle>,
        nonBlankLines: List<String>,
        inCodeBlock: Boolean,
    ): MarkdownFormatState {
        val parsedLines = nonBlankLines.map(::parseLine)
        val first = parsedLines.firstOrNull()
        val firstBlock = first?.blockStyle() ?: MarkdownBlockStyle.Paragraph
        val uniformBlock = parsedLines.isNotEmpty() && parsedLines.all {
            it.blockStyle() == firstBlock && (firstBlock != MarkdownBlockStyle.Heading || it.headingLevel == first?.headingLevel)
        }
        val block = if (uniformBlock) firstBlock else MarkdownBlockStyle.Paragraph
        val headingLevel = if (uniformBlock && block == MarkdownBlockStyle.Heading) first?.headingLevel else null
        return MarkdownFormatState(
            inline = active,
            headingLevel = headingLevel,
            block = block,
            inCodeBlock = inCodeBlock,
        )
    }

    private fun findLineStart(source: MarkdownTextSource, position: Int): Int {
        var cursor = position.coerceIn(0, source.length)
        while (cursor > 0) {
            val chunkStart = (cursor - LINE_SCAN_CHUNK_CHARS).coerceAtLeast(0)
            val chunk = source.substring(chunkStart, cursor)
            val nl = chunk.lastIndexOf('\n')
            if (nl >= 0) return chunkStart + nl + 1
            cursor = chunkStart
        }
        return 0
    }

    private fun findLineEnd(source: MarkdownTextSource, position: Int): Int {
        val len = source.length
        var cursor = position.coerceIn(0, len)
        while (cursor < len) {
            val chunkEnd = (cursor + LINE_SCAN_CHUNK_CHARS).coerceAtMost(len)
            val chunk = source.substring(cursor, chunkEnd)
            val nl = chunk.indexOf('\n')
            if (nl >= 0) return cursor + nl
            cursor = chunkEnd
        }
        return len
    }

    private fun nonBlankLines(
        source: MarkdownTextSource,
        firstStart: Int,
        from: Int,
        to: Int,
    ): List<String> {
        val lastPosition = if (to > from) (to - 1).coerceAtLeast(from) else to
        val lastEnd = findLineEnd(source, lastPosition)
        if (lastEnd <= firstStart) return emptyList()
        val slice = source.substring(firstStart, lastEnd)
        val result = mutableListOf<String>()
        var start = 0
        while (start <= slice.length) {
            val rawEnd = slice.indexOf('\n', start).let { if (it < 0) slice.length else it }
            val end = if (rawEnd > start && slice[rawEnd - 1] == '\r') rawEnd - 1 else rawEnd
            if (end > start) {
                val line = slice.substring(start, end)
                if (line.isNotBlank()) result += line
            }
            if (rawEnd >= slice.length) break
            start = rawEnd + 1
        }
        return result
    }

    private fun toggleInline(
        text: CharSequence,
        from: Int,
        to: Int,
        style: MarkdownInlineStyle,
    ): MarkdownReplacement {
        val marker = style.marker
        val length = marker.length

        if (isWrappedOutside(text, from, to, style)) {
            return removeRanges(
                text = text,
                selection = TextSelection(from, to),
                ranges = listOf(from - length until from, to until to + length),
            )
        }

        if (isWrappedInside(text, from, to, style)) {
            return removeRanges(
                text = text,
                selection = TextSelection(from + length, to - length),
                ranges = listOf(from until from + length, to - length until to),
            )
        }

        val span = findSpan(text, from, to, style)
        if (span != null) {
            return removeRanges(
                text = text,
                selection = TextSelection(from, to),
                ranges = listOf(span.openStart until span.openEnd, span.closeStart until span.closeEnd),
            )
        }

        if (from == to) {
            val updated = marker + marker
            return MarkdownReplacement(from, to, updated, TextSelection(from + length, from + length))
        }
        val updated = marker + text.substring(from, to) + marker
        return MarkdownReplacement(from, to, updated, TextSelection(from + length, to + length))
    }

    private fun isWrappedOutside(text: CharSequence, from: Int, to: Int, style: MarkdownInlineStyle): Boolean {
        val marker = style.marker
        val length = marker.length
        if (from < length || to + length > text.length) return false
        if (!text.startsWith(marker, from - length)) return false
        if (!text.startsWith(marker, to)) return false
        val char = marker[0]
        val before = runEndingAt(text, from, char)
        val after = runStartingAt(text, to, char)
        return when (style) {
            MarkdownInlineStyle.Italic, MarkdownInlineStyle.InlineCode -> before == 1 && after == 1
            MarkdownInlineStyle.Bold -> before >= 2 && after >= 2
            MarkdownInlineStyle.Strikethrough, MarkdownInlineStyle.Highlight -> before >= 2 && after >= 2
        }
    }

    private fun isWrappedInside(text: CharSequence, from: Int, to: Int, style: MarkdownInlineStyle): Boolean {
        val marker = style.marker
        val length = marker.length
        if (to - from < 2 * length) return false
        if (!text.startsWith(marker, from)) return false
        if (!text.startsWith(marker, to - length)) return false
        return when (style) {
            MarkdownInlineStyle.Italic, MarkdownInlineStyle.InlineCode -> {
                val next = text.getOrNull(from + length)
                val previous = text.getOrNull(to - length - 1)
                next != marker[0] && previous != marker[0]
            }
            else -> true
        }
    }

    private fun findSpan(
        text: CharSequence,
        from: Int,
        to: Int,
        style: MarkdownInlineStyle,
    ): Span? {
        val lineStart = if (from <= 0) 0 else text.lastIndexOf('\n', from - 1) + 1
        val lineEnd = text.indexOf('\n', from).let { if (it < 0) text.length else it }
        if (to > lineEnd) return null
        return spansInLine(text, lineStart, lineEnd)
            .filter { it.style == style && from >= it.openStart && to <= it.closeEnd }
            .minByOrNull { it.closeEnd - it.openStart }
    }

    private fun removeRanges(
        text: CharSequence,
        selection: TextSelection,
        ranges: List<IntRange>,
    ): MarkdownReplacement {
        val ordered = ranges.sortedBy { it.first }
        val start = ordered.first().first
        val end = ordered.last().last + 1
        val middle = buildString {
            var cursor = start
            for (range in ordered) {
                append(text, cursor, range.first)
                cursor = range.last + 1
            }
        }
        return MarkdownReplacement(
            start,
            end,
            middle,
            TextSelection(mapRemoved(selection.from, ranges), mapRemoved(selection.to, ranges)),
        )
    }

    private fun mapRemoved(position: Int, ranges: List<IntRange>): Int {
        var mapped = position
        for (range in ranges.sortedBy { it.first }) {
            val length = range.last - range.first + 1
            if (position >= range.last + 1) {
                mapped -= length
            } else if (position > range.first) {
                mapped -= position - range.first
            }
        }
        return mapped.coerceAtLeast(0)
    }

    private data class LinkSpan(val openStart: Int, val labelEnd: Int, val closeEnd: Int)

    private fun findLinkSpan(text: CharSequence, from: Int, to: Int): LinkSpan? {
        val lineStart = if (from <= 0) 0 else text.lastIndexOf('\n', from - 1) + 1
        val lineEnd = text.indexOf('\n', from).let { if (it < 0) text.length else it }
        if (to > lineEnd) return null
        var index = lineStart
        var best: LinkSpan? = null
        while (index < lineEnd) {
            val ch = text[index]
            if (ch == '\\') {
                index += 2
                continue
            }
            if (ch == '[') {
                var closeBracket = index + 1
                while (closeBracket < lineEnd && text[closeBracket] != ']') {
                    if (text[closeBracket] == '\\') closeBracket += 2 else closeBracket++
                }
                if (closeBracket + 1 < lineEnd && text[closeBracket] == ']' && text[closeBracket + 1] == '(') {
                    var depth = 1
                    var cursor = closeBracket + 2
                    while (cursor < lineEnd && depth > 0) {
                        when (text[cursor]) {
                            '\\' -> cursor += 2
                            '(' -> {
                                depth++
                                cursor++
                            }
                            ')' -> {
                                depth--
                                cursor++
                            }
                            else -> cursor++
                        }
                    }
                    if (depth == 0) {
                        val span = LinkSpan(index, closeBracket, cursor)
                        if (from >= span.openStart && to <= span.closeEnd) {
                            if (best == null || (span.closeEnd - span.openStart) < (best.closeEnd - best.openStart)) {
                                best = span
                            }
                        }
                        index = cursor
                        continue
                    }
                }
            }
            index++
        }
        return best
    }

    private fun applyLink(text: CharSequence, from: Int, to: Int): MarkdownReplacement {
        val existing = findLinkSpan(text, from, to)
        if (existing != null) {
            return removeRanges(
                text = text,
                selection = TextSelection(from, to),
                ranges = listOf(existing.openStart until existing.openStart + 1, existing.labelEnd until existing.closeEnd),
            )
        }
        val label = text.substring(from, to)
        val inserted = if (from == to) "[]()" else "[$label]()"
        val caret = if (from == to) from + 1 else from + label.length + 3
        return MarkdownReplacement(
            from,
            to,
            inserted,
            selection = TextSelection(caret, caret),
        )
    }

    private fun applyHeading(text: CharSequence, from: Int, to: Int, level: Int): MarkdownReplacement =
        rewriteBlockLines(
            text = text,
            from = from,
            to = to,
            isTarget = { it.headingLevel == level },
            prefixFor = { "#".repeat(level) + " " },
        )

    private enum class ListKind { Bullet, Numbered, Checklist }

    private fun applyList(text: CharSequence, from: Int, to: Int, kind: ListKind): MarkdownReplacement {
        var number = 1
        return rewriteBlockLines(
            text = text,
            from = from,
            to = to,
            isTarget = { it.blockStyle() == kind.blockStyle() },
            prefixFor = {
                when (kind) {
                    ListKind.Bullet -> "- "
                    ListKind.Numbered -> "${number++}. "
                    ListKind.Checklist -> "- [ ] "
                }
            },
        )
    }

    private fun applyQuote(text: CharSequence, from: Int, to: Int): MarkdownReplacement =
        rewriteBlockLines(
            text = text,
            from = from,
            to = to,
            isTarget = { it.blockStyle() == MarkdownBlockStyle.Quote },
            prefixFor = { "> " },
        )

    private fun rewriteBlockLines(
        text: CharSequence,
        from: Int,
        to: Int,
        isTarget: (ParsedLine) -> Boolean,
        prefixFor: () -> String,
    ): MarkdownReplacement {
        val lines = linesInRange(text, from, to)
        val parsed = lines.map { parseLine(it.text) }
        val nonBlank = parsed.filterIndexed { index, _ -> lines[index].text.isNotBlank() }
        val allTarget = nonBlank.isNotEmpty() && nonBlank.all(isTarget)
        val rewrites = lines.mapIndexedNotNull { index, line ->
            val info = parsed[index]
            if (line.text.isBlank() && from != to) return@mapIndexedNotNull null
            val prefix = if (allTarget) "" else prefixFor()
            Rewrite(
                slice = line,
                newLine = info.indent + prefix + info.content,
                oldPrefixLength = line.text.length - info.content.length,
                newPrefixLength = info.indent.length + prefix.length,
            )
        }
        return rewriteLines(text, from, to, rewrites)
    }

    private fun applyCodeBlock(text: CharSequence, from: Int, to: Int): MarkdownReplacement {
        val leading = if (from > 0 && text[from - 1] != '\n') "\n" else ""
        if (from == to) {
            val trailing = if (to < text.length && text[to] != '\n' && text[to] != '\r') "\n" else ""
            val block = "$leading```\n\n```$trailing"
            val caret = from + leading.length + 4
            return MarkdownReplacement(
                from,
                to,
                block,
                selection = TextSelection(caret, caret),
            )
        }
        val trailing = if (to < text.length && text[to] != '\n' && text[to] != '\r') "\n" else ""
        val block = "$leading```\n" + text.substring(from, to) + "\n```$trailing"
        return MarkdownReplacement(
            from,
            to,
            block,
            selection = TextSelection(from + leading.length + 4, to + leading.length + 4),
        )
    }

    private fun applyTable(text: CharSequence, from: Int, to: Int): MarkdownReplacement {
        val leading = if (from > 0 && text[from - 1] != '\n') "\n" else ""
        val trailing = if (to < text.length && text[to] != '\n' && text[to] != '\r') "\n" else ""
        val table = "|  |  |\n| --- | --- |\n|  |  |$trailing"
        val caret = from + leading.length + 2
        return MarkdownReplacement(
            from,
            to,
            leading + table,
            selection = TextSelection(caret, caret),
        )
    }

    private fun applyDivider(text: CharSequence, from: Int, to: Int): MarkdownReplacement {
        val leading = when {
            from == 0 -> "\n"
            text[from - 1] != '\n' -> "\n\n"
            else -> ""
        }
        val trailing = if (to < text.length && text[to] != '\n' && text[to] != '\r') "\n" else ""
        val block = "${leading}---\n$trailing"
        val caret = from + block.length
        return MarkdownReplacement(
            from,
            to,
            block,
            selection = TextSelection(caret, caret),
        )
    }

    private data class LineSlice(val start: Int, val end: Int, val text: String)

    private data class ParsedLine(
        val indent: String,
        val headingLevel: Int?,
        val quote: Boolean,
        val list: ListKind?,
        val content: String,
    ) {
        fun blockStyle(): MarkdownBlockStyle = when {
            headingLevel != null -> MarkdownBlockStyle.Heading
            quote -> MarkdownBlockStyle.Quote
            list == ListKind.Bullet -> MarkdownBlockStyle.BulletList
            list == ListKind.Numbered -> MarkdownBlockStyle.NumberedList
            list == ListKind.Checklist -> MarkdownBlockStyle.Checklist
            else -> MarkdownBlockStyle.Paragraph
        }
    }

    private data class Rewrite(
        val slice: LineSlice,
        val newLine: String,
        val oldPrefixLength: Int,
        val newPrefixLength: Int,
    )

    private fun parseLine(line: String): ParsedLine {
        val indent = line.takeWhile { it == ' ' || it == '\t' }
        var rest = line.substring(indent.length)
        var quote = false
        while (rest.startsWith(">")) {
            quote = true
            rest = rest.substring(1)
            if (rest.startsWith(" ")) rest = rest.substring(1)
        }
        val heading = HEADING.find(rest)
        val headingLevel = heading?.groupValues?.get(1)?.length
        if (heading != null) rest = rest.substring(heading.range.last + 1)
        val listMatch = LIST.find(rest)
        val list = listMatch?.let { match ->
            val token = match.value
            when {
                token.contains('[') -> ListKind.Checklist
                token.first().isDigit() -> ListKind.Numbered
                else -> ListKind.Bullet
            }
        }
        if (listMatch != null) rest = rest.substring(listMatch.range.last + 1)
        return ParsedLine(
            indent = indent,
            headingLevel = headingLevel,
            quote = quote,
            list = list,
            content = rest,
        )
    }

    private fun nonBlankLines(text: CharSequence, from: Int, to: Int): List<String> {
        val firstStart = if (from <= 0) 0 else text.lastIndexOf('\n', from - 1) + 1
        val lastPosition = if (to > from) (to - 1).coerceAtLeast(from) else to
        val lastStart = if (lastPosition <= 0) 0 else text.lastIndexOf('\n', lastPosition - 1) + 1
        val result = mutableListOf<String>()
        var start = firstStart
        while (start <= lastStart) {
            val rawEnd = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val end = if (rawEnd > start && text[rawEnd - 1] == '\r') rawEnd - 1 else rawEnd
            val line = text.subSequence(start, end)
            if (line.isNotBlank()) result += line.toString()
            if (rawEnd >= text.length) break
            start = rawEnd + 1
        }
        return result
    }

    private fun linesInRange(text: CharSequence, from: Int, to: Int): List<LineSlice> =
        lineSlices(text, from, to).toList()

    private fun lineSlices(text: CharSequence, from: Int, to: Int): Sequence<LineSlice> = sequence {
        val firstStart = if (from <= 0) 0 else text.lastIndexOf('\n', from - 1) + 1
        val lastPosition = if (to > from) (to - 1).coerceAtLeast(from) else to
        val lastStart = if (lastPosition <= 0) 0 else text.lastIndexOf('\n', lastPosition - 1) + 1
        var start = firstStart
        while (start <= lastStart) {
            val rawEnd = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val end = if (rawEnd > start && text[rawEnd - 1] == '\r') rawEnd - 1 else rawEnd
            yield(LineSlice(start, end, text.substring(start, end)))
            if (rawEnd >= text.length) break
            start = rawEnd + 1
        }
    }

    private fun rewriteLines(
        text: CharSequence,
        from: Int,
        to: Int,
        rewrites: List<Rewrite>,
    ): MarkdownReplacement {
        if (rewrites.isEmpty()) return MarkdownReplacement(from, from, "", TextSelection(from, to))
        val builder = StringBuilder()
        val start = rewrites.first().slice.start
        var cursor = start
        var newFrom = from
        var newTo = to
        var fromMapped = false
        var toMapped = false

        for (rewrite in rewrites) {
            val slice = rewrite.slice
            builder.append(text, cursor, slice.start)
            val lineStartInNew = start + builder.length
            builder.append(rewrite.newLine)
            cursor = slice.end

            fun mapLocal(position: Int): Int {
                val local = position - slice.start
                return if (local >= rewrite.oldPrefixLength) {
                    local + (rewrite.newPrefixLength - rewrite.oldPrefixLength)
                } else {
                    rewrite.newPrefixLength
                }
            }

            if (!fromMapped && from in slice.start..slice.end) {
                newFrom = lineStartInNew + mapLocal(from)
                fromMapped = true
            }
            if (!toMapped && to in slice.start..slice.end) {
                newTo = lineStartInNew + mapLocal(to)
                toMapped = true
            }
        }

        fun deltaBefore(position: Int): Int = rewrites
            .filter { it.slice.end < position }
            .sumOf { it.newLine.length - it.slice.text.length }

        if (!fromMapped) newFrom = from + deltaBefore(from)
        if (!toMapped) newTo = to + deltaBefore(to)
        return MarkdownReplacement(start, cursor, builder.toString(), TextSelection(newFrom, newTo))
    }

    private data class Span(
        val style: MarkdownInlineStyle,
        val openStart: Int,
        val openEnd: Int,
        val closeStart: Int,
        val closeEnd: Int,
    )

    private fun spansInLine(text: CharSequence, lineStart: Int, lineEnd: Int): List<Span> {
        val spans = mutableListOf<Span>()
        val open = mutableMapOf<Pair<MarkdownInlineStyle, Char>, IntRange>()
        var index = lineStart
        while (index < lineEnd) {
            val char = text[index]
            if (char == '\\') {
                index += 2
                continue
            }
            val runEnd = when (char) {
                '*', '_', '~', '=', '`' -> {
                    var end = index
                    while (end < lineEnd && text[end] == char) end++
                    end
                }
                else -> index
            }
            if (runEnd == index) {
                index++
                continue
            }
            val runLength = runEnd - index
            when (char) {
                '*', '_' -> when {
                    runLength == 1 -> toggleSpan(spans, open, MarkdownInlineStyle.Italic, char, index, index + 1)
                    runLength == 2 -> toggleSpan(spans, open, MarkdownInlineStyle.Bold, char, index, index + 2)
                    else -> {
                        toggleSpan(spans, open, MarkdownInlineStyle.Bold, char, index, index + 2)
                        toggleSpan(spans, open, MarkdownInlineStyle.Italic, char, runEnd - 1, runEnd)
                    }
                }
                '~' -> if (runLength >= 2) {
                    toggleSpan(spans, open, MarkdownInlineStyle.Strikethrough, char, index, index + 2)
                }
                '=' -> if (runLength >= 2) {
                    toggleSpan(spans, open, MarkdownInlineStyle.Highlight, char, index, index + 2)
                }
                '`' -> toggleSpan(spans, open, MarkdownInlineStyle.InlineCode, char, index, index + 1)
            }
            index = runEnd
        }
        return spans
    }

    private fun toggleSpan(
        spans: MutableList<Span>,
        open: MutableMap<Pair<MarkdownInlineStyle, Char>, IntRange>,
        style: MarkdownInlineStyle,
        delimiter: Char,
        start: Int,
        end: Int,
    ) {
        val key = style to delimiter
        val previous = open.remove(key)
        if (previous == null) {
            open[key] = start until end
        } else {
            spans += Span(style, previous.first, previous.last + 1, start, end)
        }
    }

    private fun runEndingAt(text: CharSequence, position: Int, char: Char): Int {
        var count = 0
        var index = position - 1
        while (index >= 0 && text[index] == char) {
            count++
            index--
        }
        return count
    }

    private fun runStartingAt(text: CharSequence, position: Int, char: Char): Int {
        var count = 0
        var index = position
        while (index < text.length && text[index] == char) {
            count++
            index++
        }
        return count
    }

    private val MarkdownInlineStyle.marker: String
        get() = when (this) {
            MarkdownInlineStyle.Bold -> "**"
            MarkdownInlineStyle.Italic -> "*"
            MarkdownInlineStyle.Strikethrough -> "~~"
            MarkdownInlineStyle.Highlight -> "=="
            MarkdownInlineStyle.InlineCode -> "`"
        }

    private fun ListKind.blockStyle(): MarkdownBlockStyle = when (this) {
        ListKind.Bullet -> MarkdownBlockStyle.BulletList
        ListKind.Numbered -> MarkdownBlockStyle.NumberedList
        ListKind.Checklist -> MarkdownBlockStyle.Checklist
    }

    private val HEADING = Regex("^(#{1,6})\\s+")
    private val LIST = Regex("^([-*+]\\s+\\[[ xX]]\\s+|[-*+]\\s+|\\d+[.)]\\s+)")
    private const val LINE_SCAN_CHUNK_CHARS = 256
}

class FenceIndex {
    private val lock = FenceLock()
    private val starts = mutableListOf(0)
    private val states = mutableListOf<FenceMarker?>(null)
    private var previous: CharSequence = ""
    private var trackedSource: Any? = null
    private var trackedVersion: Long = -1L

    fun isInside(text: CharSequence, end: Int): Boolean = lock.withLock {
        if (end < 0 || text.isEmpty()) return@withLock false
        val clampedEnd = end.coerceAtMost(text.length)
        if (trackedSource != null) {
            resetTracked(null, -1L)
            previous = ""
        }
        if (text !== previous) {
            val limit = minOf(starts.last(), text.length, previous.length)
            val old = previous
            var prefix = 0
            if (old is String && text is String) {
                while (prefix < limit) {
                    val size = minOf(8 * 1024, limit - prefix)
                    if (!text.regionMatches(prefix, old, prefix, size)) break
                    prefix += size
                }
            }
            while (prefix < limit && old[prefix] == text[prefix]) prefix++
            val retained = starts.binarySearch(prefix).let { if (it >= 0) it + 1 else -it - 1 }
            starts.subList(retained, starts.size).clear()
            states.subList(retained, states.size).clear()
            previous = text
        }
        val line = starts.binarySearch(clampedEnd).let { if (it >= 0) it else -it - 2 }
        var start = starts[line]
        var fence = states[line]
        while (start < clampedEnd) {
            val newline = text.indexOf('\n', start)
            val stop = if (newline < 0) clampedEnd else minOf(newline, clampedEnd)
            val content = text.subSequence(start, stop)
            fence = when {
                fence == null -> parseFenceOpening(content)
                isFenceClosing(content, fence) -> null
                else -> fence
            }
            if (newline < 0) break
            start = newline + 1
            if (start > starts.last()) {
                starts.add(start)
                states.add(fence)
            }
        }
        fence != null
    }

    fun isInside(source: MarkdownTextSource, end: Int): Boolean = lock.withLock {
        val totalLength = source.length
        if (end < 0 || totalLength == 0) return@withLock false
        val clampedEnd = end.coerceAtMost(totalLength)
        if (source is VersionedMarkdownTextSource) {
            val currentVersion = source.version
            if (trackedSource !== source) {
                resetTracked(source, currentVersion)
            } else if (trackedVersion != currentVersion) {
                val deltas = source.editRangesSince(trackedVersion)
                if (deltas != null) {
                    if (deltas.isNotEmpty()) {
                        val minEditStart = deltas.minOf { it.start }
                        val retained = starts.binarySearch(minEditStart)
                            .let { if (it >= 0) it + 1 else -it - 1 }
                            .coerceAtLeast(1)
                        starts.subList(retained, starts.size).clear()
                        states.subList(retained, states.size).clear()
                    }
                    trackedVersion = currentVersion
                } else {
                    resetTracked(source, currentVersion)
                }
            }
            if (starts.last() > totalLength) {
                resetTracked(source, currentVersion)
            }
        } else {
            resetTracked(null, -1L)
        }

        val line = starts.binarySearch(clampedEnd).let { if (it >= 0) it else -it - 2 }
        var start = starts[line]
        var fence = states[line]
        var chunkStart = -1
        var chunk = ""
        val scanLimit = minOf(totalLength, clampedEnd + 1)

        while (start < clampedEnd) {
            var newline = -1
            var scanPos = start
            var lineBuilder: StringBuilder? = null
            while (scanPos < scanLimit) {
                if (chunkStart < 0 || scanPos < chunkStart || scanPos >= chunkStart + chunk.length) {
                    chunkStart = scanPos
                    val chunkEnd = minOf(scanLimit, chunkStart + FENCE_SCAN_CHUNK_CHARS)
                    chunk = source.substring(chunkStart, chunkEnd)
                }
                val localPos = scanPos - chunkStart
                val localNl = chunk.indexOf('\n', localPos)
                if (localNl >= 0) {
                    newline = chunkStart + localNl
                    val stop = minOf(newline, clampedEnd)
                    if (lineBuilder != null) {
                        val appendEnd = (stop - chunkStart).coerceAtLeast(localPos)
                        lineBuilder.append(chunk, localPos, appendEnd)
                    }
                    break
                }
                val chunkEndAbs = chunkStart + chunk.length
                val stopInChunk = minOf(chunkEndAbs, clampedEnd)
                if (lineBuilder == null && chunkEndAbs < scanLimit) {
                    lineBuilder = StringBuilder(stopInChunk - start + 64)
                }
                if (lineBuilder != null && stopInChunk > scanPos) {
                    lineBuilder.append(chunk, localPos, stopInChunk - chunkStart)
                }
                scanPos = chunkEndAbs
            }
            val stop = if (newline < 0) clampedEnd else minOf(newline, clampedEnd)
            val content: CharSequence = when {
                lineBuilder != null -> lineBuilder
                stop <= start -> ""
                else -> chunk.subSequence(start - chunkStart, stop - chunkStart)
            }
            fence = when {
                fence == null -> parseFenceOpening(content)
                isFenceClosing(content, fence) -> null
                else -> fence
            }
            if (newline < 0) break
            start = newline + 1
            if (start > starts.last()) {
                starts.add(start)
                states.add(fence)
            }
        }
        fence != null
    }

    private fun resetTracked(source: Any?, version: Long) {
        starts.clear()
        starts.add(0)
        states.clear()
        states.add(null)
        previous = ""
        trackedSource = source
        trackedVersion = version
    }

    companion object {
        private const val FENCE_SCAN_CHUNK_CHARS = 4 * 1024
    }
}

data class FenceMarker(val char: Char, val length: Int)

fun parseFenceOpening(line: CharSequence): FenceMarker? {
    var index = 0
    while (index < line.length && index < 4 && line[index] == ' ') index++
    if (index == 4 || index >= line.length) return null
    val marker = line[index]
    if (marker != '`' && marker != '~') return null
    var runEnd = index
    while (runEnd < line.length && line[runEnd] == marker) runEnd++
    val length = runEnd - index
    if (length < 3) return null
    if (marker == '`') {
        for (i in runEnd until line.length) {
            if (line[i] == '`') return null
        }
    }
    return FenceMarker(marker, length)
}

fun isFenceClosing(line: CharSequence, open: FenceMarker): Boolean {
    var index = 0
    while (index < line.length && index < 4 && line[index] == ' ') index++
    if (index == 4 || index >= line.length || line[index] != open.char) return false
    var runEnd = index
    while (runEnd < line.length && line[runEnd] == open.char) runEnd++
    if (runEnd - index < open.length) return false
    for (i in runEnd until line.length) {
        val ch = line[i]
        if (ch != ' ' && ch != '\t' && ch != '\r') return false
    }
    return true
}

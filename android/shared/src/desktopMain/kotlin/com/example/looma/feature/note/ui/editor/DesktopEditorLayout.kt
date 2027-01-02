package com.example.looma.feature.note.ui.editor

import kotlin.math.ceil

data class VisualLineSlice(
    val localStart: Int,
    val localEnd: Int,
    val topPx: Float,
    val bottomPx: Float,
)

data class MeasuredParagraph(
    val lines: List<VisualLineSlice>,
    val heightPx: Float,
    val firstBaselinePx: Int,
    val xForLocalOffset: (Int) -> Float,
    val localOffsetForPosition: (Float, Float) -> Int,
    val payload: Any? = null,
)

interface DesktopParagraphMeasurer {
    val defaultLineHeightPx: Float
    val defaultFirstBaselinePx: Int
    val estimatedCharWidthPx: Float
    val estimatedWideCharWidthPx: Float
        get() = estimatedCharWidthPx * 2f
    fun measure(paragraphText: String, maxWidthPx: Int): MeasuredParagraph
}

data class ParagraphSpan(
    val index: Int,
    val startOffset: Int,
    val endOffset: Int,
    val text: String,
)

data class VisibleParagraph(
    val span: ParagraphSpan,
    val topPx: Float,
    val measured: MeasuredParagraph,
)

class DesktopEditorLayout(
    private var measurer: DesktopParagraphMeasurer,
) {
    private var lastVersion: Long = -1L
    private var lastWidthPx: Int = -1
    private var paragraphTexts: MutableList<String> = ArrayList()
    private var paragraphStarts: IntArray = IntArray(0)
    private var measuredCache: MutableList<MeasuredParagraph?> = ArrayList()
    private var heights: FloatArray = FloatArray(0)
    private var fenwick: FloatArray = FloatArray(1)
    private var totalHeight: Float = 0f

    val totalHeightPx: Float get() = totalHeight
    val paragraphCount: Int get() = paragraphTexts.size
    val widthPx: Int get() = lastWidthPx
    val isReady: Boolean get() = lastWidthPx > 0 && paragraphTexts.isNotEmpty()
    val defaultLineHeightPx: Float get() = measurer.defaultLineHeightPx

    val firstRowBaselinePx: Int
        get() {
            if (paragraphTexts.isEmpty() || lastWidthPx <= 0) return measurer.defaultFirstBaselinePx
            return ensureMeasured(0).firstBaselinePx
        }

    fun updateMeasurer(newMeasurer: DesktopParagraphMeasurer) {
        if (measurer === newMeasurer) return
        measurer = newMeasurer
        lastVersion = -1L
    }

    fun sync(buffer: NoteBuffer, widthPx: Int): Boolean {
        if (widthPx <= 0) return false
        val version = buffer.version
        if (version == lastVersion && widthPx == lastWidthPx && paragraphTexts.isNotEmpty()) return false
        if (paragraphTexts.isNotEmpty() && lastVersion >= 0L && widthPx == lastWidthPx) {
            val deltas = buffer.deltasSince(lastVersion)
            if (deltas != null) {
                var allApplied = true
                for (delta in deltas) {
                    if (!applyDelta(delta)) {
                        allApplied = false
                        break
                    }
                }
                if (allApplied) {
                    lastVersion = version
                    return true
                }
            }
        }
        return sync(buffer.snapshot(), version, widthPx)
    }

    fun sync(text: String, version: Long, widthPx: Int): Boolean {
        if (widthPx <= 0) return false
        if (version == lastVersion && widthPx == lastWidthPx && paragraphTexts.isNotEmpty()) return false
        val split = splitLines(text)
        val count = split.size
        val starts = IntArray(count)
        val newMeasured = ArrayList<MeasuredParagraph?>(count)
        val newHeights = FloatArray(count)
        var offset = 0
        for (i in 0 until count) {
            val lineText = split[i]
            starts[i] = offset
            newMeasured.add(null)
            newHeights[i] = estimateParagraphHeight(lineText, widthPx)
            offset += lineText.length + 1
        }
        paragraphTexts = split
        paragraphStarts = starts
        measuredCache = newMeasured
        heights = newHeights
        rebuildFenwickFromHeights()
        lastVersion = version
        lastWidthPx = widthPx
        return true
    }

    fun applyDelta(delta: TextEditDelta, newVersion: Long? = null): Boolean {
        if (lastWidthPx <= 0 || paragraphTexts.isEmpty()) return false
        val oldCount = paragraphTexts.size
        val docLength = paragraphStarts[oldCount - 1] + paragraphTexts[oldCount - 1].length
        val start = delta.start
        val end = delta.start + delta.deletedLength
        if (start < 0 || delta.deletedLength < 0 || end > docLength) return false
        if (delta.deletedLength == 0 && delta.insertedText.isEmpty()) {
            if (newVersion != null) lastVersion = newVersion
            return true
        }

        val firstIdx = paragraphIndexAtChar(start)
        val lastIdx = paragraphIndexAtChar(end)
        val prefixLen = (start - paragraphStarts[firstIdx]).coerceIn(0, paragraphTexts[firstIdx].length)
        val suffixStart = (end - paragraphStarts[lastIdx]).coerceIn(0, paragraphTexts[lastIdx].length)
        val prefix = paragraphTexts[firstIdx].substring(0, prefixLen)
        val suffix = paragraphTexts[lastIdx].substring(suffixStart)
        val combined = buildString(prefix.length + delta.insertedText.length + suffix.length) {
            append(prefix)
            append(delta.insertedText)
            append(suffix)
        }
        val replacementLines = splitLines(combined)
        val replacedCount = lastIdx - firstIdx + 1
        val insertedCount = replacementLines.size
        val lengthDelta = delta.insertedText.length - delta.deletedLength

        if (insertedCount == replacedCount) {
            var runningStart = paragraphStarts[firstIdx]
            for (offset in 0 until insertedCount) {
                val idx = firstIdx + offset
                val lineText = replacementLines[offset]
                paragraphTexts[idx] = lineText
                paragraphStarts[idx] = runningStart
                measuredCache[idx] = null
                val oldHeight = heights[idx]
                val newHeight = estimateParagraphHeight(lineText, lastWidthPx)
                if (oldHeight != newHeight) {
                    heights[idx] = newHeight
                    val heightDelta = newHeight - oldHeight
                    fenwickAdd(idx, heightDelta)
                    totalHeight += heightDelta
                }
                runningStart += lineText.length + 1
            }
            if (lengthDelta != 0) {
                for (i in (lastIdx + 1) until oldCount) {
                    paragraphStarts[i] += lengthDelta
                }
            }
        } else {
            val newSize = oldCount - replacedCount + insertedCount
            val newTexts = ArrayList<String>(newSize)
            val newMeasured = ArrayList<MeasuredParagraph?>(newSize)
            val newStarts = IntArray(newSize)
            val newHeights = FloatArray(newSize)

            for (i in 0 until firstIdx) {
                newTexts.add(paragraphTexts[i])
                newMeasured.add(measuredCache[i])
                newStarts[i] = paragraphStarts[i]
                newHeights[i] = heights[i]
            }

            var runningStart = paragraphStarts[firstIdx]
            for (offset in 0 until insertedCount) {
                val idx = firstIdx + offset
                val lineText = replacementLines[offset]
                newTexts.add(lineText)
                newMeasured.add(null)
                newStarts[idx] = runningStart
                newHeights[idx] = estimateParagraphHeight(lineText, lastWidthPx)
                runningStart += lineText.length + 1
            }

            val countDelta = insertedCount - replacedCount
            for (i in (lastIdx + 1) until oldCount) {
                val newIdx = i + countDelta
                newTexts.add(paragraphTexts[i])
                newMeasured.add(measuredCache[i])
                newStarts[newIdx] = paragraphStarts[i] + lengthDelta
                newHeights[newIdx] = heights[i]
            }

            paragraphTexts = newTexts
            measuredCache = newMeasured
            paragraphStarts = newStarts
            heights = newHeights
            rebuildFenwickFromHeights()
        }

        if (newVersion != null) {
            lastVersion = newVersion
        }
        return true
    }

    fun visibleParagraphs(scrollTopPx: Float, viewportHeightPx: Float): List<VisibleParagraph> {
        if (paragraphTexts.isEmpty() || lastWidthPx <= 0 || viewportHeightPx <= 0f) return emptyList()
        val startIdx = paragraphIndexAtY(scrollTopPx.coerceAtLeast(0f))
        val viewportBottom = scrollTopPx.coerceAtLeast(0f) + viewportHeightPx
        val result = mutableListOf<VisibleParagraph>()
        var idx = startIdx
        while (idx < paragraphTexts.size) {
            val top = paragraphTopPx(idx)
            if (top > viewportBottom && result.isNotEmpty()) break
            val measured = ensureMeasured(idx)
            val updatedTop = paragraphTopPx(idx)
            result.add(VisibleParagraph(paragraphSpan(idx), updatedTop, measured))
            if (updatedTop + measured.heightPx >= viewportBottom) break
            idx++
        }
        return result
    }

    fun verticalTopFor(charOffset: Int): Float {
        if (paragraphTexts.isEmpty() || lastWidthPx <= 0) return 0f
        val idx = paragraphIndexAtChar(charOffset)
        val measured = ensureMeasured(idx)
        val top = paragraphTopPx(idx)
        val local = (charOffset - paragraphStarts[idx]).coerceIn(0, paragraphTexts[idx].length)
        val line = visualLineForLocalOffset(measured.lines, local)
        return (top + line.topPx).coerceAtLeast(0f)
    }

    fun verticalBottomFor(charOffset: Int): Float {
        if (paragraphTexts.isEmpty() || lastWidthPx <= 0) return 0f
        val idx = paragraphIndexAtChar(charOffset)
        val measured = ensureMeasured(idx)
        val top = paragraphTopPx(idx)
        val local = (charOffset - paragraphStarts[idx]).coerceIn(0, paragraphTexts[idx].length)
        val line = visualLineForLocalOffset(measured.lines, local)
        return (top + line.bottomPx).coerceAtLeast(0f)
    }

    fun xOffsetForChar(charOffset: Int): Float {
        if (paragraphTexts.isEmpty() || lastWidthPx <= 0) return 0f
        val idx = paragraphIndexAtChar(charOffset)
        val measured = ensureMeasured(idx)
        val local = (charOffset - paragraphStarts[idx]).coerceIn(0, paragraphTexts[idx].length)
        return measured.xForLocalOffset(local)
    }

    fun charOffsetForPosition(xPx: Float, yPx: Float): Int {
        if (paragraphTexts.isEmpty() || lastWidthPx <= 0) return 0
        val clampedY = yPx.coerceIn(0f, totalHeight.coerceAtLeast(0f))
        val idx = paragraphIndexAtY(clampedY)
        val measured = ensureMeasured(idx)
        val top = paragraphTopPx(idx)
        val localY = (clampedY - top).coerceIn(0f, (measured.heightPx - 0.5f).coerceAtLeast(0f))
        val localOffset = measured.localOffsetForPosition(xPx.coerceAtLeast(0f), localY)
            .coerceIn(0, paragraphTexts[idx].length)
        return paragraphStarts[idx] + localOffset
    }

    fun moveVertical(charOffset: Int, deltaLines: Int, preferredX: Float? = null): Int {
        if (paragraphTexts.isEmpty() || lastWidthPx <= 0) return charOffset
        val targetX = preferredX ?: xOffsetForChar(charOffset)
        val currentTop = verticalTopFor(charOffset)
        val currentBottom = verticalBottomFor(charOffset)
        val rowHeight = (currentBottom - currentTop).coerceAtLeast(measurer.defaultLineHeightPx)
        val targetY = if (deltaLines < 0) {
            (currentTop + deltaLines * rowHeight + rowHeight * 0.5f).coerceAtLeast(0f)
        } else {
            (currentBottom + (deltaLines - 1) * rowHeight + rowHeight * 0.5f)
                .coerceAtMost((totalHeight - 1f).coerceAtLeast(0f))
        }
        return charOffsetForPosition(targetX, targetY)
    }

    fun lineBoundsFor(charOffset: Int): IntRange {
        if (paragraphTexts.isEmpty() || lastWidthPx <= 0) return 0..0
        val idx = paragraphIndexAtChar(charOffset)
        val startOffset = paragraphStarts[idx]
        val measured = ensureMeasured(idx)
        val local = (charOffset - startOffset).coerceIn(0, paragraphTexts[idx].length)
        val line = visualLineForLocalOffset(measured.lines, local)
        return (startOffset + line.localStart)..(startOffset + line.localEnd)
    }

    fun ensureMeasured(index: Int): MeasuredParagraph {
        val cached = measuredCache[index]
        if (cached != null) return cached
        val measured = measurer.measure(paragraphTexts[index], lastWidthPx)
        measuredCache[index] = measured
        val oldHeight = heights[index]
        val newHeight = measured.heightPx.coerceAtLeast(1f)
        if (oldHeight != newHeight) {
            heights[index] = newHeight
            val delta = newHeight - oldHeight
            fenwickAdd(index, delta)
            totalHeight += delta
        }
        return measured
    }

    fun paragraphAtChar(charOffset: Int): VisibleParagraph? {
        if (paragraphTexts.isEmpty() || lastWidthPx <= 0) return null
        val idx = paragraphIndexAtChar(charOffset)
        val measured = ensureMeasured(idx)
        return VisibleParagraph(paragraphSpan(idx), paragraphTopPx(idx), measured)
    }

    fun paragraphTopPx(index: Int): Float = if (index <= 0) 0f else fenwickPrefixSum(index - 1)

    private fun paragraphSpan(index: Int): ParagraphSpan {
        val text = paragraphTexts[index]
        val start = paragraphStarts[index]
        return ParagraphSpan(
            index = index,
            startOffset = start,
            endOffset = start + text.length,
            text = text,
        )
    }

    private fun paragraphIndexAtChar(charOffset: Int): Int {
        val target = charOffset.coerceAtLeast(0)
        var lo = 0
        var hi = paragraphTexts.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val start = paragraphStarts[mid]
            val end = start + paragraphTexts[mid].length
            when {
                target < start -> hi = mid - 1
                target > end -> lo = mid + 1
                else -> return mid
            }
        }
        return lo.coerceIn(0, paragraphTexts.lastIndex)
    }

    private fun paragraphIndexAtY(yPx: Float): Int {
        if (paragraphTexts.size <= 1 || yPx <= 0f) return 0
        if (yPx >= totalHeight) return paragraphTexts.lastIndex
        var lo = 0
        var hi = paragraphTexts.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val bottom = fenwickPrefixSum(mid)
            if (yPx < bottom) {
                hi = mid
            } else {
                lo = mid + 1
            }
        }
        return lo.coerceIn(0, paragraphTexts.lastIndex)
    }

    private fun visualLineForLocalOffset(lines: List<VisualLineSlice>, local: Int): VisualLineSlice {
        if (lines.size <= 1) return lines.first()
        for (i in lines.indices) {
            val line = lines[i]
            val isLast = i == lines.lastIndex
            if (local < line.localEnd || (isLast && local <= line.localEnd)) {
                return line
            }
        }
        return lines.last()
    }

    private fun estimateParagraphHeight(text: String, widthPx: Int): Float {
        val rowHeight = measurer.defaultLineHeightPx.coerceAtLeast(1f)
        if (text.isEmpty()) return rowHeight
        val narrowWidth = measurer.estimatedCharWidthPx.coerceAtLeast(1f)
        val wideWidth = measurer.estimatedWideCharWidthPx.coerceAtLeast(narrowWidth)
        val effectiveWidth = widthPx.toFloat().coerceAtLeast(1f)
        var estimatedWidthPx = 0f
        for (i in text.indices) {
            estimatedWidthPx += if (isWideEstimateChar(text[i])) wideWidth else narrowWidth
        }
        val estLines = ceil(estimatedWidthPx / effectiveWidth).toInt().coerceAtLeast(1)
        return estLines * rowHeight
    }

    private fun rebuildFenwickFromHeights() {
        val size = heights.size
        val tree = FloatArray(size + 1)
        var sum = 0f
        for (i in 0 until size) {
            val h = heights[i]
            sum += h
            val treeIdx = i + 1
            tree[treeIdx] += h
            val parent = treeIdx + (treeIdx and -treeIdx)
            if (parent <= size) {
                tree[parent] += tree[treeIdx]
            }
        }
        fenwick = tree
        totalHeight = sum
    }

    private fun fenwickAdd(index: Int, delta: Float) {
        var i = index + 1
        while (i < fenwick.size) {
            fenwick[i] += delta
            i += i and -i
        }
    }

    private fun fenwickPrefixSum(index: Int): Float {
        var sum = 0f
        var i = (index + 1).coerceAtMost(fenwick.lastIndex)
        while (i > 0) {
            sum += fenwick[i]
            i -= i and -i
        }
        return sum
    }

    private fun splitLines(text: String): ArrayList<String> {
        val result = ArrayList<String>()
        var start = 0
        while (true) {
            val nl = text.indexOf('\n', start)
            if (nl < 0) {
                result.add(text.substring(start))
                break
            }
            result.add(text.substring(start, nl))
            start = nl + 1
        }
        return result
    }
}

internal fun isWideEstimateChar(ch: Char): Boolean {
    val code = ch.code
    return code in 0x1100..0x11FF ||
        code in 0x2E80..0x9FFF ||
        code in 0xAC00..0xD7AF ||
        code in 0xF900..0xFAFF ||
        code in 0xFE10..0xFE1F ||
        code in 0xFE30..0xFE6F ||
        code in 0xFF00..0xFF60 ||
        code in 0xFFE0..0xFFE6
}

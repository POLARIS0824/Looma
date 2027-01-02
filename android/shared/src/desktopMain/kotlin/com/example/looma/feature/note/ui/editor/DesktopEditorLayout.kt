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
    private var paragraphs: List<ParagraphSpan> = emptyList()
    private var measuredCache: Array<MeasuredParagraph?> = emptyArray()
    private var heights: FloatArray = FloatArray(0)
    private var fenwick: FloatArray = FloatArray(1)
    private var totalHeight: Float = 0f

    val totalHeightPx: Float get() = totalHeight
    val paragraphCount: Int get() = paragraphs.size
    val widthPx: Int get() = lastWidthPx
    val isReady: Boolean get() = lastWidthPx > 0 && paragraphs.isNotEmpty()
    val defaultLineHeightPx: Float get() = measurer.defaultLineHeightPx

    val firstRowBaselinePx: Int
        get() {
            if (paragraphs.isEmpty() || lastWidthPx <= 0) return measurer.defaultFirstBaselinePx
            return ensureMeasured(0).firstBaselinePx
        }

    fun updateMeasurer(newMeasurer: DesktopParagraphMeasurer) {
        if (measurer === newMeasurer) return
        measurer = newMeasurer
        lastVersion = -1L
    }

    fun sync(text: String, version: Long, widthPx: Int): Boolean {
        if (widthPx <= 0) return false
        if (version == lastVersion && widthPx == lastWidthPx && paragraphs.isNotEmpty()) return false
        val split = splitParagraphs(text)
        paragraphs = split
        measuredCache = arrayOfNulls(split.size)
        heights = FloatArray(split.size)
        fenwick = FloatArray(split.size + 1)
        totalHeight = 0f
        val rowHeight = measurer.defaultLineHeightPx.coerceAtLeast(1f)
        val charWidth = measurer.estimatedCharWidthPx.coerceAtLeast(1f)
        val charsPerLine = (widthPx / charWidth).coerceAtLeast(1f)
        for (i in split.indices) {
            val len = split[i].text.length
            val estLines = if (len == 0) 1 else ceil(len / charsPerLine).toInt().coerceAtLeast(1)
            val estHeight = estLines * rowHeight
            heights[i] = estHeight
            fenwickAdd(i, estHeight)
            totalHeight += estHeight
        }
        lastVersion = version
        lastWidthPx = widthPx
        return true
    }

    fun visibleParagraphs(scrollTopPx: Float, viewportHeightPx: Float): List<VisibleParagraph> {
        if (paragraphs.isEmpty() || lastWidthPx <= 0 || viewportHeightPx <= 0f) return emptyList()
        val startIdx = paragraphIndexAtY(scrollTopPx.coerceAtLeast(0f))
        val viewportBottom = scrollTopPx.coerceAtLeast(0f) + viewportHeightPx
        val result = mutableListOf<VisibleParagraph>()
        var idx = startIdx
        while (idx < paragraphs.size) {
            val top = paragraphTopPx(idx)
            if (top > viewportBottom && result.isNotEmpty()) break
            val measured = ensureMeasured(idx)
            val updatedTop = paragraphTopPx(idx)
            result.add(VisibleParagraph(paragraphs[idx], updatedTop, measured))
            if (updatedTop + measured.heightPx >= viewportBottom) break
            idx++
        }
        return result
    }

    fun verticalTopFor(charOffset: Int): Float {
        if (paragraphs.isEmpty() || lastWidthPx <= 0) return 0f
        val idx = paragraphIndexAtChar(charOffset)
        val span = paragraphs[idx]
        val measured = ensureMeasured(idx)
        val top = paragraphTopPx(idx)
        val local = (charOffset - span.startOffset).coerceIn(0, span.text.length)
        val line = visualLineForLocalOffset(measured.lines, local)
        return (top + line.topPx).coerceAtLeast(0f)
    }

    fun verticalBottomFor(charOffset: Int): Float {
        if (paragraphs.isEmpty() || lastWidthPx <= 0) return 0f
        val idx = paragraphIndexAtChar(charOffset)
        val span = paragraphs[idx]
        val measured = ensureMeasured(idx)
        val top = paragraphTopPx(idx)
        val local = (charOffset - span.startOffset).coerceIn(0, span.text.length)
        val line = visualLineForLocalOffset(measured.lines, local)
        return (top + line.bottomPx).coerceAtLeast(0f)
    }

    fun xOffsetForChar(charOffset: Int): Float {
        if (paragraphs.isEmpty() || lastWidthPx <= 0) return 0f
        val idx = paragraphIndexAtChar(charOffset)
        val span = paragraphs[idx]
        val measured = ensureMeasured(idx)
        val local = (charOffset - span.startOffset).coerceIn(0, span.text.length)
        return measured.xForLocalOffset(local)
    }

    fun charOffsetForPosition(xPx: Float, yPx: Float): Int {
        if (paragraphs.isEmpty() || lastWidthPx <= 0) return 0
        val clampedY = yPx.coerceIn(0f, totalHeight.coerceAtLeast(0f))
        val idx = paragraphIndexAtY(clampedY)
        val span = paragraphs[idx]
        val measured = ensureMeasured(idx)
        val top = paragraphTopPx(idx)
        val localY = (clampedY - top).coerceIn(0f, (measured.heightPx - 0.5f).coerceAtLeast(0f))
        val localOffset = measured.localOffsetForPosition(xPx.coerceAtLeast(0f), localY)
            .coerceIn(0, span.text.length)
        return span.startOffset + localOffset
    }

    fun moveVertical(charOffset: Int, deltaLines: Int, preferredX: Float? = null): Int {
        if (paragraphs.isEmpty() || lastWidthPx <= 0) return charOffset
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
        if (paragraphs.isEmpty() || lastWidthPx <= 0) return 0..0
        val idx = paragraphIndexAtChar(charOffset)
        val span = paragraphs[idx]
        val measured = ensureMeasured(idx)
        val local = (charOffset - span.startOffset).coerceIn(0, span.text.length)
        val line = visualLineForLocalOffset(measured.lines, local)
        return (span.startOffset + line.localStart)..(span.startOffset + line.localEnd)
    }

    fun ensureMeasured(index: Int): MeasuredParagraph {
        val cached = measuredCache[index]
        if (cached != null) return cached
        val measured = measurer.measure(paragraphs[index].text, lastWidthPx)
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
        if (paragraphs.isEmpty() || lastWidthPx <= 0) return null
        val idx = paragraphIndexAtChar(charOffset)
        val measured = ensureMeasured(idx)
        return VisibleParagraph(paragraphs[idx], paragraphTopPx(idx), measured)
    }

    fun paragraphTopPx(index: Int): Float = if (index <= 0) 0f else fenwickPrefixSum(index - 1)

    private fun paragraphIndexAtChar(charOffset: Int): Int {
        val target = charOffset.coerceAtLeast(0)
        var lo = 0
        var hi = paragraphs.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val span = paragraphs[mid]
            when {
                target < span.startOffset -> hi = mid - 1
                target > span.endOffset -> lo = mid + 1
                else -> return mid
            }
        }
        return lo.coerceIn(0, paragraphs.lastIndex)
    }

    private fun paragraphIndexAtY(yPx: Float): Int {
        if (paragraphs.size <= 1 || yPx <= 0f) return 0
        if (yPx >= totalHeight) return paragraphs.lastIndex
        var lo = 0
        var hi = paragraphs.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val bottom = fenwickPrefixSum(mid)
            if (yPx < bottom) {
                hi = mid
            } else {
                lo = mid + 1
            }
        }
        return lo.coerceIn(0, paragraphs.lastIndex)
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

    private fun splitParagraphs(text: String): List<ParagraphSpan> {
        val result = mutableListOf<ParagraphSpan>()
        var start = 0
        var index = 0
        while (true) {
            val nl = text.indexOf('\n', start)
            if (nl < 0) {
                result.add(ParagraphSpan(index, start, text.length, text.substring(start)))
                break
            }
            result.add(ParagraphSpan(index, start, nl, text.substring(start, nl)))
            start = nl + 1
            index++
        }
        return result
    }
}

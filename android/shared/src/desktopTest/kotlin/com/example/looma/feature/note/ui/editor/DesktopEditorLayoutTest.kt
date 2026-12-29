package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.lazy.LazyListState
import com.example.looma.core.ui.markdown.PreparedMarkdown
import com.example.looma.core.ui.markdown.indexAt
import com.example.looma.core.ui.markdown.prepareMarkdown
import com.example.looma.feature.note.ui.NoteModeScroll
import com.example.looma.feature.note.ui.ReadingAnchor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.floor

private class MonospaceParagraphMeasurer(
    private val charWidthPx: Float = 10f,
    private val rowHeightPx: Float = 20f,
) : DesktopParagraphMeasurer {
    override val defaultLineHeightPx: Float = rowHeightPx
    override val defaultFirstBaselinePx: Int = 16
    override val estimatedCharWidthPx: Float = charWidthPx

    override fun measure(paragraphText: String, maxWidthPx: Int): MeasuredParagraph {
        val charsPerLine = floor(maxWidthPx / charWidthPx).toInt().coerceAtLeast(1)
        if (paragraphText.isEmpty()) {
            val line = VisualLineSlice(localStart = 0, localEnd = 0, topPx = 0f, bottomPx = rowHeightPx)
            return MeasuredParagraph(
                lines = listOf(line),
                heightPx = rowHeightPx,
                firstBaselinePx = defaultFirstBaselinePx,
                xForLocalOffset = { 0f },
                localOffsetForPosition = { _, _ -> 0 },
            )
        }
        val lineCount = ceil(paragraphText.length.toDouble() / charsPerLine).toInt().coerceAtLeast(1)
        val lines = List(lineCount) { idx ->
            val start = idx * charsPerLine
            val end = ((idx + 1) * charsPerLine).coerceAtMost(paragraphText.length)
            VisualLineSlice(
                localStart = start,
                localEnd = end,
                topPx = idx * rowHeightPx,
                bottomPx = (idx + 1) * rowHeightPx,
            )
        }
        return MeasuredParagraph(
            lines = lines,
            heightPx = lineCount * rowHeightPx,
            firstBaselinePx = defaultFirstBaselinePx,
            xForLocalOffset = { local ->
                val clamped = local.coerceIn(0, paragraphText.length)
                val lineIdx = (clamped / charsPerLine).coerceAtMost(lineCount - 1)
                val col = clamped - lineIdx * charsPerLine
                col * charWidthPx
            },
            localOffsetForPosition = { xPx, yPx ->
                val lineIdx = floor(yPx / rowHeightPx).toInt().coerceIn(0, lineCount - 1)
                val line = lines[lineIdx]
                val col = (xPx / charWidthPx).toInt().coerceIn(0, line.localEnd - line.localStart)
                (line.localStart + col).coerceIn(0, paragraphText.length)
            },
        )
    }
}

class DesktopEditorLayoutTest {

    @Test
    fun wrappedParagraphGeometryVerticalMetricsAndNavigation() {
        val measurer = MonospaceParagraphMeasurer(charWidthPx = 10f, rowHeightPx = 20f)
        val layout = DesktopEditorLayout(measurer)
        val text = "0123456789abcdefghij\nshort\nklmnopqrstuvwxyz"
        layout.sync(text, version = 1L, widthPx = 100)

        assertEquals(0f, layout.verticalTopFor(0), 0.01f)
        assertEquals(20f, layout.verticalBottomFor(0), 0.01f)
        assertEquals(20f, layout.verticalTopFor(10), 0.01f)
        assertEquals(40f, layout.verticalBottomFor(10), 0.01f)
        assertEquals(40f, layout.verticalTopFor(21), 0.01f)
        assertEquals(60f, layout.verticalBottomFor(21), 0.01f)
        assertEquals(60f, layout.verticalTopFor(27), 0.01f)
        assertEquals(80f, layout.verticalTopFor(37), 0.01f)

        assertEquals(30f, layout.xOffsetForChar(13), 0.01f)
        assertEquals(13, layout.charOffsetForPosition(30f, 25f))

        val movedDown = layout.moveVertical(3, deltaLines = 1)
        assertEquals(13, movedDown)
        val movedUp = layout.moveVertical(13, deltaLines = -1)
        assertEquals(3, movedUp)
        assertEquals(10..20, layout.lineBoundsFor(15))
    }

    @Test
    fun viewportCaptureScrollToYScrollToFractionAndWheelHeaderCollapse() {
        val measurer = MonospaceParagraphMeasurer(charWidthPx = 10f, rowHeightPx = 20f)
        val layout = DesktopEditorLayout(measurer)
        val body = (0 until 100).joinToString("\n") { "Paragraph $it with enough text to wrap across multiple lines easily" }
        val buffer = NoteBuffer(initialText = body)
        val controller = NoteEditorController(buffer)
        controller.headerHeightPx = 60f

        val viewport = DesktopEditorViewport(controller, layout)
        var lastScrollY = -1
        viewport.bind { lastScrollY = it }
        viewport.updateViewportSize(widthPx = 200, heightPx = 300)

        assertTrue(controller.isLayoutReady)
        assertTrue(viewport.scrollMaxY > 0)

        val topPos = controller.captureScrollPosition()
        assertNotNull(topPos)
        assertTrue(topPos!!.atTop)
        assertEquals(0, topPos.sourceOffset)

        viewport.scrollByWheel(40f)
        assertEquals(40f, controller.headerOffsetPx, 0.01f)
        assertEquals(0, viewport.scrollOffsetY)

        viewport.scrollByWheel(50f)
        assertEquals(60f, controller.headerOffsetPx, 0.01f)
        assertEquals(30, viewport.scrollOffsetY)
        assertEquals(90, lastScrollY)

        controller.scrollToY(400)
        assertEquals(400, viewport.scrollOffsetY)
        assertEquals(60f, controller.headerOffsetPx, 0.01f)

        val midPos = controller.captureScrollPosition()
        assertNotNull(midPos)
        assertTrue(midPos!!.sourceOffset > 0)

        controller.scrollToFraction(0.5f)
        assertTrue(viewport.scrollOffsetY > 0)

        controller.scrollToFraction(0f)
        assertEquals(0f, controller.headerOffsetPx, 0.01f)
        assertEquals(0, viewport.scrollOffsetY)
    }

    @Test
    fun largeNoteOver500KbOutlineJumpAndReadToEditModeScroll() = runTest {
        val builder = StringBuilder(600_000)
        val headingOffsets = mutableListOf<Int>()
        val filler = "This is a realistic markdown paragraph line with enough words to wrap across multiple visual lines on desktop. "
        for (section in 0 until 250) {
            headingOffsets += builder.length
            builder.append("## Section $section\n\n")
            repeat(18) {
                builder.append(filler).append('\n')
            }
            builder.append('\n')
        }
        val largeMarkdown = builder.toString()
        assertTrue("Expected >500KB note, got ${largeMarkdown.length}", largeMarkdown.length > 500_000)

        val measurer = MonospaceParagraphMeasurer(charWidthPx = 8f, rowHeightPx = 22f)
        val layout = DesktopEditorLayout(measurer)
        val buffer = NoteBuffer(initialText = largeMarkdown)
        val controller = NoteEditorController(buffer)
        controller.headerHeightPx = 72f

        val viewport = DesktopEditorViewport(controller, layout)
        viewport.bind {}
        viewport.updateViewportSize(widthPx = 640, heightPx = 800)

        val prepared = prepareMarkdown(largeMarkdown) as PreparedMarkdown.Ready
        assertTrue(prepared.blocks.isNotEmpty())

        val targetHeadingOffset = headingOffsets[200]
        val headingTopY = controller.verticalTopFor(targetHeadingOffset)
        assertTrue(headingTopY > 0f)
        controller.scrollToY(headingTopY.toInt())

        val captured = controller.captureScrollPosition()
        assertNotNull(captured)
        assertTrue(captured!!.sourceOffset >= targetHeadingOffset - 200)
        assertTrue(captured.sourceOffset <= targetHeadingOffset + 200)

        val blockIndex = prepared.blocks.indexAt(captured.sourceOffset, bodyStart = 0)
        assertNotNull(blockIndex)
        assertTrue(blockIndex!! > 0)

        val anchor = ReadingAnchor.read(prepared.blocks, bodyStart = 0, index = blockIndex, fraction = 0f)
        val modeScroll = NoteModeScroll(LazyListState(), controller)
        controller.scrollToY(0)
        assertEquals(0, viewport.scrollOffsetY)

        modeScroll.restoreEdit(anchor)
        assertTrue(viewport.scrollOffsetY > 0)
        val roundTripped = controller.captureScrollPosition()
        assertNotNull(roundTripped)
        assertTrue(roundTripped!!.sourceOffset >= targetHeadingOffset - 300)
        assertTrue(roundTripped.sourceOffset <= targetHeadingOffset + 300)
    }

    @Test
    fun updateMeasurerPreservesSizeClampsScrollOffsetAndUpdatesHeights() {
        val initialMeasurer = MonospaceParagraphMeasurer(charWidthPx = 10f, rowHeightPx = 20f)
        val layout = DesktopEditorLayout(initialMeasurer)
        val body = (0 until 40).joinToString("\n") { "Paragraph $it sample line" }
        val buffer = NoteBuffer(initialText = body)
        val controller = NoteEditorController(buffer)
        val viewport = DesktopEditorViewport(controller, layout)
        viewport.bind {}

        val preSizeMeasurer = MonospaceParagraphMeasurer(charWidthPx = 10f, rowHeightPx = 24f)
        viewport.updateMeasurer(preSizeMeasurer)
        assertEquals(0, viewport.viewportWidthPx)
        assertEquals(0, viewport.layoutRevision)
        assertTrue(!controller.isLayoutReady)

        viewport.updateViewportSize(widthPx = 300, heightPx = 200)
        assertTrue(controller.isLayoutReady)
        assertEquals(300, viewport.viewportWidthPx)
        assertEquals(200, viewport.viewportHeightPx)
        val initialTotalHeight = layout.totalHeightPx
        val initialRevision = viewport.layoutRevision
        assertEquals(24f, layout.verticalBottomFor(0) - layout.verticalTopFor(0), 0.01f)

        val targetScroll = viewport.scrollMaxY
        controller.scrollToY(targetScroll)
        assertEquals(targetScroll, viewport.scrollOffsetY)

        val zoomedInMeasurer = MonospaceParagraphMeasurer(charWidthPx = 15f, rowHeightPx = 36f)
        viewport.updateMeasurer(zoomedInMeasurer)
        assertTrue(controller.isLayoutReady)
        assertEquals(300, viewport.viewportWidthPx)
        assertEquals(200, viewport.viewportHeightPx)
        assertTrue(viewport.layoutRevision > initialRevision)
        assertTrue(layout.totalHeightPx > initialTotalHeight)
        assertEquals(36f, layout.verticalBottomFor(0) - layout.verticalTopFor(0), 0.01f)
        assertEquals(targetScroll, viewport.scrollOffsetY)
        assertEquals(viewport.scrollMaxY.toFloat(), controller.scrollMetrics.maxOffsetPx, 0.01f)

        val zoomedInBottom = viewport.scrollMaxY
        controller.scrollToY(zoomedInBottom)
        assertEquals(zoomedInBottom, viewport.scrollOffsetY)

        val revBeforeZoomOut = viewport.layoutRevision
        val zoomedOutMeasurer = MonospaceParagraphMeasurer(charWidthPx = 6f, rowHeightPx = 12f)
        viewport.updateMeasurer(zoomedOutMeasurer)
        assertTrue(controller.isLayoutReady)
        assertEquals(300, viewport.viewportWidthPx)
        assertEquals(200, viewport.viewportHeightPx)
        assertTrue(viewport.layoutRevision > revBeforeZoomOut)
        assertEquals(12f, layout.verticalBottomFor(0) - layout.verticalTopFor(0), 0.01f)
        assertTrue(viewport.scrollMaxY < zoomedInBottom)
        assertEquals(viewport.scrollMaxY, viewport.scrollOffsetY)
        assertEquals(viewport.scrollMaxY.toFloat(), controller.scrollMetrics.maxOffsetPx, 0.01f)
        assertEquals(viewport.scrollOffsetY.toFloat(), controller.scrollMetrics.offsetPx, 0.01f)
    }
}

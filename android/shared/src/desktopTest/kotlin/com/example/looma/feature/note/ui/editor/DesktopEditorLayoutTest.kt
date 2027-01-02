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

    @Test
    fun incrementalPatchingMatchesFreshSyncAcrossSingleLineEnterBackspacePasteAndUndoRedo() {
        val delegate = PieceTableTextEngine("alpha\nbeta gamma\ndelta\nepsilon")
        val countingEngine = CountingNoteTextEngine(delegate)
        val buffer = NoteBuffer(initialText = "alpha\nbeta gamma\ndelta\nepsilon", engine = countingEngine)
        val measurer = MonospaceParagraphMeasurer(charWidthPx = 10f, rowHeightPx = 20f)
        val layout = DesktopEditorLayout(measurer)
        val widthPx = 80

        assertTrue(layout.sync(buffer, widthPx))
        val snapshotsAfterInit = countingEngine.snapshotCalls

        fun assertMatchesFreshSync(step: String) {
            val fresh = DesktopEditorLayout(measurer)
            val fullText = delegate.snapshot()
            fresh.sync(fullText, version = buffer.version, widthPx = widthPx)
            assertEquals("$step: paragraphCount", fresh.paragraphCount, layout.paragraphCount)
            for (i in 0 until fresh.paragraphCount) {
                layout.ensureMeasured(i)
                fresh.ensureMeasured(i)
            }
            assertEquals("$step: totalHeightPx", fresh.totalHeightPx, layout.totalHeightPx, 0.01f)
            for (i in 0 until fresh.paragraphCount) {
                assertEquals("$step: top[$i]", fresh.paragraphTopPx(i), layout.paragraphTopPx(i), 0.01f)
            }
            for (offset in 0..fullText.length) {
                assertEquals("$step: verticalTop[$offset]", fresh.verticalTopFor(offset), layout.verticalTopFor(offset), 0.01f)
                assertEquals("$step: verticalBottom[$offset]", fresh.verticalBottomFor(offset), layout.verticalBottomFor(offset), 0.01f)
            }
            assertEquals("$step: no extra snapshots", snapshotsAfterInit, countingEngine.snapshotCalls)
        }

        buffer.replaceRange(6, 10, "BETA-LONG-WORD", isolateUndo = true)
        assertTrue(layout.sync(buffer, widthPx))
        assertMatchesFreshSync("single-line replace")

        val enterPos = 10
        buffer.replaceRange(enterPos, enterPos, "\n", isolateUndo = true)
        assertTrue(layout.sync(buffer, widthPx))
        assertMatchesFreshSync("enter split")

        buffer.replaceRange(enterPos, enterPos + 1, "", isolateUndo = true)
        assertTrue(layout.sync(buffer, widthPx))
        assertMatchesFreshSync("backspace merge across newline")

        buffer.replaceRange(2, 18, "one\ntwo\nthree\nfour", isolateUndo = true)
        assertTrue(layout.sync(buffer, widthPx))
        assertMatchesFreshSync("multi-line paste across paragraphs")

        while (buffer.canUndo) {
            buffer.undo()
            assertTrue(layout.sync(buffer, widthPx))
            assertMatchesFreshSync("undo v=${buffer.version}")
        }

        while (buffer.canRedo) {
            buffer.redo()
            assertTrue(layout.sync(buffer, widthPx))
            assertMatchesFreshSync("redo v=${buffer.version}")
        }
    }

    @Test
    fun incrementalSyncPreservesMeasuredCacheForUntouchedParagraphsAndRebuildsOnlyOnWidthOrMeasurerChange() {
        val text = (0 until 10).joinToString("\n") { "Paragraph $it content" }
        val delegate = PieceTableTextEngine(text)
        val countingEngine = CountingNoteTextEngine(delegate)
        val buffer = NoteBuffer(initialText = text, engine = countingEngine)
        val measurer = CountingMonospaceMeasurer(charWidthPx = 10f, rowHeightPx = 20f)
        val layout = DesktopEditorLayout(measurer)

        assertTrue(layout.sync(buffer, widthPx = 120))
        for (i in 0 until layout.paragraphCount) {
            layout.ensureMeasured(i)
        }
        assertEquals(10, measurer.measureCalls)
        val snapshotsAfterInit = countingEngine.snapshotCalls

        val p5Start = layout.paragraphAtChar(text.indexOf("Paragraph 5"))!!.span.startOffset
        buffer.replaceRange(p5Start, p5Start, "X", isolateUndo = true)
        assertTrue(layout.sync(buffer, widthPx = 120))
        assertEquals(snapshotsAfterInit, countingEngine.snapshotCalls)

        measurer.measureCalls = 0
        for (i in 0 until layout.paragraphCount) {
            layout.ensureMeasured(i)
        }
        assertEquals(1, measurer.measureCalls)

        buffer.replaceRange(p5Start + 1, p5Start + 1, "\nNewLine", isolateUndo = true)
        assertTrue(layout.sync(buffer, widthPx = 120))
        assertEquals(snapshotsAfterInit, countingEngine.snapshotCalls)

        measurer.measureCalls = 0
        for (i in 0 until layout.paragraphCount) {
            layout.ensureMeasured(i)
        }
        assertEquals(2, measurer.measureCalls)

        assertTrue(layout.sync(buffer, widthPx = 200))
        measurer.measureCalls = 0
        for (i in 0 until layout.paragraphCount) {
            layout.ensureMeasured(i)
        }
        assertEquals(layout.paragraphCount, measurer.measureCalls)

        val newMeasurer = CountingMonospaceMeasurer(charWidthPx = 12f, rowHeightPx = 24f)
        layout.updateMeasurer(newMeasurer)
        assertTrue(layout.sync(buffer, widthPx = 200))
        for (i in 0 until layout.paragraphCount) {
            layout.ensureMeasured(i)
        }
        assertEquals(layout.paragraphCount, newMeasurer.measureCalls)
    }

    @Test
    fun cjkHeightEstimateAccountsForWideGlyphsAndEditingScrolledCjkNoteProducesNoScrollJump() {
        val cjkParagraph = "中文排版测试段落包含足够多的汉字以便在窄视口中自动折行显示"
        val latinParagraph = "a".repeat(cjkParagraph.length)
        val measurer = ScriptAwareTestMeasurer(narrowWidthPx = 8f, wideWidthPx = 16f, rowHeightPx = 20f)

        val cjkLayout = DesktopEditorLayout(measurer)
        cjkLayout.sync(cjkParagraph, version = 0L, widthPx = 160)
        val latinLayout = DesktopEditorLayout(measurer)
        latinLayout.sync(latinParagraph, version = 0L, widthPx = 160)
        assertTrue(cjkLayout.totalHeightPx > latinLayout.totalHeightPx)
        val estimatedCjkHeight = cjkLayout.totalHeightPx
        val measuredCjkHeight = cjkLayout.ensureMeasured(0).heightPx
        assertEquals(measuredCjkHeight, estimatedCjkHeight, 0.01f)

        val cjkDoc = (0 until 40).joinToString("\n") { idx ->
            "第${idx}段：${cjkParagraph}"
        }
        val delegate = PieceTableTextEngine(cjkDoc)
        val countingEngine = CountingNoteTextEngine(delegate)
        val buffer = NoteBuffer(initialText = cjkDoc, engine = countingEngine)
        val controller = NoteEditorController(buffer)
        val layout = DesktopEditorLayout(measurer)
        val viewport = DesktopEditorViewport(controller, layout)
        viewport.bind {}
        viewport.updateViewportSize(widthPx = 160, heightPx = 200)

        val targetOffset = cjkDoc.indexOf("第25段")
        val targetTop = layout.verticalTopFor(targetOffset)
        controller.scrollToY(targetTop.toInt())
        val scrollBeforeEdit = viewport.scrollOffsetY
        assertTrue(scrollBeforeEdit > 0)

        for (i in 0 until 25) {
            layout.ensureMeasured(i)
        }
        val topOfParagraph25Before = layout.paragraphTopPx(25)
        val snapshotsBeforeTyping = countingEngine.snapshotCalls
        val measuresBeforeTyping = measurer.measureCalls

        buffer.replaceRange(targetOffset + 4, targetOffset + 4, "新")
        viewport.syncLayout()
        viewport.ensureOffsetVisible(buffer.selection.end)

        assertEquals(snapshotsBeforeTyping, countingEngine.snapshotCalls)
        assertEquals(topOfParagraph25Before, layout.paragraphTopPx(25), 0.01f)
        assertEquals(scrollBeforeEdit, viewport.scrollOffsetY)
        assertEquals(measuresBeforeTyping + 1, measurer.measureCalls)
    }
}

private class CountingNoteTextEngine(
    private val delegate: PieceTableTextEngine,
) : NoteTextEngine by delegate {
    var snapshotCalls: Int = 0

    override fun snapshot(): String {
        snapshotCalls++
        return delegate.snapshot()
    }
}

private class CountingMonospaceMeasurer(
    charWidthPx: Float = 10f,
    rowHeightPx: Float = 20f,
) : DesktopParagraphMeasurer {
    private val delegate = MonospaceParagraphMeasurer(charWidthPx = charWidthPx, rowHeightPx = rowHeightPx)
    var measureCalls: Int = 0

    override val defaultLineHeightPx: Float get() = delegate.defaultLineHeightPx
    override val defaultFirstBaselinePx: Int get() = delegate.defaultFirstBaselinePx
    override val estimatedCharWidthPx: Float get() = delegate.estimatedCharWidthPx

    override fun measure(paragraphText: String, maxWidthPx: Int): MeasuredParagraph {
        measureCalls++
        return delegate.measure(paragraphText, maxWidthPx)
    }
}

private class ScriptAwareTestMeasurer(
    private val narrowWidthPx: Float = 8f,
    private val wideWidthPx: Float = 16f,
    private val rowHeightPx: Float = 20f,
) : DesktopParagraphMeasurer {
    var measureCalls: Int = 0

    override val defaultLineHeightPx: Float = rowHeightPx
    override val defaultFirstBaselinePx: Int = 16
    override val estimatedCharWidthPx: Float = narrowWidthPx
    override val estimatedWideCharWidthPx: Float = wideWidthPx

    override fun measure(paragraphText: String, maxWidthPx: Int): MeasuredParagraph {
        measureCalls++
        val width = maxWidthPx.toFloat().coerceAtLeast(1f)
        if (paragraphText.isEmpty()) {
            val line = VisualLineSlice(0, 0, 0f, rowHeightPx)
            return MeasuredParagraph(
                lines = listOf(line),
                heightPx = rowHeightPx,
                firstBaselinePx = defaultFirstBaselinePx,
                xForLocalOffset = { 0f },
                localOffsetForPosition = { _, _ -> 0 },
            )
        }
        var totalWidth = 0f
        for (ch in paragraphText) {
            totalWidth += if (isWideEstimateChar(ch)) wideWidthPx else narrowWidthPx
        }
        val lineCount = ceil(totalWidth / width).toInt().coerceAtLeast(1)
        val lines = List(lineCount) { idx ->
            val start = (idx * paragraphText.length) / lineCount
            val end = ((idx + 1) * paragraphText.length) / lineCount
            VisualLineSlice(start, end, idx * rowHeightPx, (idx + 1) * rowHeightPx)
        }
        return MeasuredParagraph(
            lines = lines,
            heightPx = lineCount * rowHeightPx,
            firstBaselinePx = defaultFirstBaselinePx,
            xForLocalOffset = { 0f },
            localOffsetForPosition = { _, _ -> 0 },
        )
    }
}

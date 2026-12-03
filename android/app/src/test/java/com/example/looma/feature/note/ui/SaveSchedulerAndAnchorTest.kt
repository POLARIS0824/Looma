package com.example.looma.feature.note.ui

import com.example.looma.domain.markdown.ReadingBlock
import com.example.looma.domain.markdown.ReadingBlocks
import com.example.looma.feature.note.ui.editor.EditScrollPosition
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SaveSchedulerAndAnchorTest {

    @Test
    fun singleEditFiresOnceAtDebounceMillisAndNotBefore() = runTest {
        var saveCount = 0
        val scheduler = SaveScheduler(scope = backgroundScope) { saveCount++ }

        scheduler.onEdit()
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS - 1)
        runCurrent()
        assertEquals(0, saveCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, saveCount)

        advanceTimeBy(SaveScheduler.MAX_WAIT_MILLIS)
        runCurrent()
        assertEquals(1, saveCount)
    }

    @Test
    fun repeatedEditsResetDebounceTimer() = runTest {
        var saveCount = 0
        val scheduler = SaveScheduler(scope = backgroundScope) { saveCount++ }

        scheduler.onEdit()
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS - 500)
        runCurrent()
        assertEquals(0, saveCount)

        scheduler.onEdit()
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS - 1)
        runCurrent()
        assertEquals(0, saveCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, saveCount)
    }

    @Test
    fun continuousEditsFireAtMaxWaitMillisAndStartFreshCycle() = runTest {
        var saveCount = 0
        val scheduler = SaveScheduler(scope = backgroundScope) { saveCount++ }

        val step = 1_000L
        val stepsBeforeMaxWait = (SaveScheduler.MAX_WAIT_MILLIS / step).toInt()
        scheduler.onEdit()
        repeat(stepsBeforeMaxWait - 1) {
            advanceTimeBy(step)
            runCurrent()
            scheduler.onEdit()
        }

        advanceTimeBy(step - 1)
        runCurrent()
        assertEquals(0, saveCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, saveCount)

        // Next edit after max-wait fire starts a fresh debounce/max-wait cycle.
        scheduler.onEdit()
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS - 1)
        runCurrent()
        assertEquals(1, saveCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, saveCount)
    }

    @Test
    fun cancelStopsBothDebounceAndMaxWaitTimers() = runTest {
        var saveCount = 0
        val scheduler = SaveScheduler(scope = backgroundScope) { saveCount++ }

        scheduler.onEdit()
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS / 2)
        runCurrent()
        scheduler.cancel()

        advanceTimeBy(SaveScheduler.MAX_WAIT_MILLIS + SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()
        assertEquals(0, saveCount)
    }

    @Test
    fun readingAnchorHandlesEmptyBlocksAndOutOfBoundsIndicesWithoutNegativeOffsets() {
        val emptyAnchor = ReadingAnchor.read(
            blocks = emptyList(),
            bodyStart = 12,
            index = 0,
            fraction = 0.5f,
        )
        assertTrue(emptyAnchor.atTop)
        assertNull(emptyAnchor.block)
        assertEquals(12, emptyAnchor.sourceOffset)
        assertEquals(0f, emptyAnchor.fractionInBlock, 0.0001f)

        val negativeTop = ReadingAnchor.atDocumentTop(bodyStart = -5)
        assertTrue(negativeTop.atTop)
        assertTrue(negativeTop.sourceOffset >= 0)

        val blocks = listOf(ReadingBlock(0, 10), ReadingBlock(10, 25))
        val belowBounds = ReadingAnchor.read(blocks, bodyStart = 4, index = -3, fraction = -0.5f)
        assertFalse(belowBounds.atTop)
        assertEquals(ReadingBlock(4, 14), belowBounds.block)
        assertEquals(4, belowBounds.sourceOffset)
        assertEquals(0f, belowBounds.fractionInBlock, 0.0001f)

        val aboveBounds = ReadingAnchor.read(blocks, bodyStart = 4, index = 99, fraction = 1.8f)
        assertFalse(aboveBounds.atTop)
        assertEquals(ReadingBlock(14, 29), aboveBounds.block)
        assertEquals(14, aboveBounds.sourceOffset)
        assertEquals(1f, aboveBounds.fractionInBlock, 0.0001f)
    }

    @Test
    fun readingAnchorEditClampsNegativeOffsetsAndInvalidFractions() {
        val clamped = ReadingAnchor.edit(
            sourceOffset = -10,
            block = null,
            fraction = Float.NaN,
            atTop = false,
        )
        assertTrue(clamped.sourceOffset >= 0)
        assertEquals(0f, clamped.fractionInBlock, 0.0001f)
    }

    @Test
    fun readingBlocksIndexAtAndEditScrollPositionHandleBoundariesAndOutOfBounds() {
        assertNull(ReadingBlocks.indexAt(emptyList(), sourceOffset = 0, bodyStart = 0))
        assertNull(
            ReadingBlocks.indexAt(
                listOf(ReadingBlock(0, 5, hasContent = false)),
                sourceOffset = 2,
                bodyStart = 0,
            ),
        )

        val blocks = listOf(
            ReadingBlock(0, 10, hasContent = true),
            ReadingBlock(10, 25, hasContent = true),
        )
        val bodyStart = 5

        // Negative / pre-body offset degrades to first content block.
        assertEquals(0, ReadingBlocks.indexAt(blocks, sourceOffset = -10, bodyStart = bodyStart))
        assertEquals(0, ReadingBlocks.indexAt(blocks, sourceOffset = 0, bodyStart = bodyStart))
        // Boundary between block 0 [5, 15) and block 1 [15, 30).
        assertEquals(0, ReadingBlocks.indexAt(blocks, sourceOffset = 14, bodyStart = bodyStart))
        assertEquals(1, ReadingBlocks.indexAt(blocks, sourceOffset = 15, bodyStart = bodyStart))
        // Past document end degrades to last content block.
        assertEquals(1, ReadingBlocks.indexAt(blocks, sourceOffset = 500, bodyStart = bodyStart))

        val shiftedBlock = blocks[0].shift(bodyStart) // [5, 15)
        assertEquals(0f, EditScrollPosition(sourceOffset = 0, atTop = false).fractionIn(shiftedBlock), 0.0001f)
        assertEquals(0.5f, EditScrollPosition(sourceOffset = 10, atTop = false).fractionIn(shiftedBlock), 0.0001f)
        assertEquals(1f, EditScrollPosition(sourceOffset = 25, atTop = false).fractionIn(shiftedBlock), 0.0001f)
        assertEquals(0f, EditScrollPosition(sourceOffset = 10, atTop = false).fractionIn(ReadingBlock(10, 10)), 0.0001f)
    }
}

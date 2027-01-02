package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.ui.markdown.PreparedMarkdown
import com.example.looma.core.ui.markdown.prepareMarkdownOnCurrentThread
import com.example.looma.feature.note.domain.FenceIndex
import com.example.looma.feature.note.domain.MarkdownBlockStyle
import com.example.looma.feature.note.domain.MarkdownEditing
import com.example.looma.feature.note.domain.MarkdownInlineStyle
import com.example.looma.feature.note.domain.TextSelection
import com.example.looma.feature.note.ui.NoteDraft
import com.example.looma.feature.note.ui.NoteMode
import com.example.looma.feature.note.ui.READ_PREVIEW_IDLE_MILLIS
import com.example.looma.feature.note.ui.VersionedPreview
import com.example.looma.feature.note.ui.prepareNotePreview
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.intellij.markdown.parser.CancellationToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class SnapshotCountingEngine(
    private val delegate: NoteTextEngine,
) : NoteTextEngine by delegate {
    var snapshotCalls: Int = 0
        private set

    override fun snapshot(): String {
        snapshotCalls++
        return delegate.snapshot()
    }

    fun rawText(): String = delegate.snapshot()
}

class TypingSnapshotEliminationTest {

    @Test
    fun formatStateAndFenceIndexMatchFullTextAcrossEditsPastesFencesAndUndoRedo() {
        val longLine = "prefix " + "a".repeat(5_200) + " **bold** " + "b".repeat(400)
        val initial = buildString {
            appendLine("# Heading One")
            appendLine("Plain **bold** and *italic* and ~~strike~~ and ==mark== and `code`")
            appendLine("- bullet one")
            appendLine("- bullet two")
            appendLine("```kotlin")
            appendLine("val inside = **notBold**")
            appendLine("```")
            appendLine(longLine)
            appendLine("~~~")
            appendLine("tilde code")
            appendLine("~~~")
            append("> quoted line")
        }
        val counting = SnapshotCountingEngine(createNoteTextEngine(initial))
        val buffer = NoteBuffer(initialText = initial, engine = counting)
        val fences = FenceIndex()

        fun assertParity(selection: TextSelection) {
            val expected = MarkdownEditing.formatState(counting.rawText(), selection)
            val actual = MarkdownEditing.formatState(buffer, selection, fences)
            assertEquals("Mismatch for selection=$selection", expected, actual)
            assertEquals(0, counting.snapshotCalls)
        }

        val initialText = counting.rawText()
        val probeOffsets = listOf(
            0,
            2,
            initialText.indexOf("bold") + 2,
            initialText.indexOf("italic") + 2,
            initialText.indexOf("bullet one") + 2,
            initialText.indexOf("```kotlin") + 2,
            initialText.indexOf("notBold") + 2,
            initialText.indexOf(longLine) + 5_212,
            initialText.indexOf("tilde code") + 2,
            initialText.length,
        )
        for (offset in probeOffsets) {
            assertParity(TextSelection(offset, offset))
        }
        val bulletStart = initialText.indexOf("- bullet one")
        val bulletEnd = initialText.indexOf("- bullet two") + "- bullet two".length
        assertParity(TextSelection(bulletStart, bulletEnd))
        assertParity(TextSelection(bulletEnd, bulletStart))

        val boldPos = counting.rawText().indexOf("bold") + 4
        buffer.replaceRange(boldPos, boldPos, "er")
        assertParity(TextSelection(boldPos, boldPos))
        assertEquals(setOf(MarkdownInlineStyle.Bold), MarkdownEditing.formatState(buffer, TextSelection(boldPos, boldPos), fences).inline)

        val insideFencePos = counting.rawText().indexOf("notBold")
        buffer.replaceRange(insideFencePos, insideFencePos, "x")
        assertParity(TextSelection(insideFencePos + 1, insideFencePos + 1))
        assertTrue(MarkdownEditing.formatState(buffer, TextSelection(insideFencePos + 1, insideFencePos + 1), fences).inCodeBlock)

        val closingFencePos = counting.rawText().indexOf("```\n$longLine")
        buffer.replaceRange(closingFencePos, closingFencePos + 3, "plain", isolateUndo = true)
        val afterRemovedClose = counting.rawText().indexOf("**bold**", startIndex = closingFencePos) + 3
        assertParity(TextSelection(afterRemovedClose, afterRemovedClose))
        assertTrue(MarkdownEditing.formatState(buffer, TextSelection(afterRemovedClose, afterRemovedClose), fences).inCodeBlock)

        val pastePos = counting.rawText().indexOf("```kotlin")
        buffer.replaceRange(
            pastePos,
            pastePos,
            "## Pasted Heading\n1. first\n2. second\n```\npasted code\n```\n",
            isolateUndo = true,
        )
        val pastedHeadingPos = counting.rawText().indexOf("Pasted Heading") + 2
        assertParity(TextSelection(pastedHeadingPos, pastedHeadingPos))
        val pastedHeadingState = MarkdownEditing.formatState(buffer, TextSelection(pastedHeadingPos, pastedHeadingPos), fences)
        assertEquals(MarkdownBlockStyle.Heading, pastedHeadingState.block)
        assertEquals(2, pastedHeadingState.headingLevel)

        val pastedCodePos = counting.rawText().indexOf("pasted code") + 2
        assertParity(TextSelection(pastedCodePos, pastedCodePos))
        assertTrue(MarkdownEditing.formatState(buffer, TextSelection(pastedCodePos, pastedCodePos), fences).inCodeBlock)

        assertTrue(buffer.canUndo)
        buffer.undo()
        assertParity(TextSelection(afterRemovedClose.coerceAtMost(buffer.length), afterRemovedClose.coerceAtMost(buffer.length)))

        buffer.undo()
        val restoredLongLineBold = counting.rawText().indexOf("**bold**", startIndex = counting.rawText().indexOf("prefix ")) + 3
        assertParity(TextSelection(restoredLongLineBold, restoredLongLineBold))
        assertFalse(MarkdownEditing.formatState(buffer, TextSelection(restoredLongLineBold, restoredLongLineBold), fences).inCodeBlock)

        assertTrue(buffer.canRedo)
        buffer.redo()
        val redoneLongLineBold = counting.rawText().indexOf("**bold**", startIndex = counting.rawText().indexOf("prefix ")) + 3
        assertParity(TextSelection(redoneLongLineBold, redoneLongLineBold))
        assertTrue(MarkdownEditing.formatState(buffer, TextSelection(redoneLongLineBold, redoneLongLineBold), fences).inCodeBlock)

        assertEquals(0, counting.snapshotCalls)
    }

    @Test
    fun continuousEditModeTypingOnLargeNoteTriggersZeroSnapshots() {
        val block = "# Section\nSome **bold** and *italic* text in a large Markdown note.\n```\nval code = 42\n```\n- item one\n- item two\n\n"
        val repeatCount = (600 * 1024) / block.length + 1
        val largeNote = buildString(repeatCount * block.length) {
            repeat(repeatCount) { append(block) }
        }
        assertTrue(largeNote.length >= 512 * 1024)

        val counting = SnapshotCountingEngine(createNoteTextEngine(largeNote))
        val buffer = NoteBuffer(initialText = largeNote, engine = counting)
        val fences = FenceIndex()

        var caret = largeNote.length - 40
        for (i in 0 until 150) {
            val ch = ('a' + (i % 26)).toString()
            buffer.replaceRange(caret, caret, ch)
            caret += 1
            MarkdownEditing.formatState(buffer, TextSelection(caret, caret), fences)
        }
        for (i in 0 until 30) {
            buffer.replaceRange(caret - 1, caret, "")
            caret -= 1
            MarkdownEditing.formatState(buffer, TextSelection(caret, caret), fences)
        }
        buffer.replaceRange(caret - 1, caret, "Z", isolateUndo = true)
        MarkdownEditing.formatState(buffer, TextSelection(caret, caret), fences)
        buffer.undo()
        MarkdownEditing.formatState(buffer, TextSelection(caret, caret), fences)
        buffer.redo()
        MarkdownEditing.formatState(buffer, TextSelection(caret, caret), fences)

        assertEquals(0, counting.snapshotCalls)
    }

    @Test
    fun noteDraftDirtyCheckAvoidsFullSnapshotOnSameLengthEditsAndBackspace() {
        val initial = "Line of text for dirty checking.\n".repeat(16_000)
        val draft = NoteDraft()
        draft.replaceFromDisk(initial, NoteRevision.Known("rev1"))

        assertFalse(draft.isDirty)
        draft.buffer.replaceRange(0, 0, "X")
        assertTrue(draft.isDirty)
        draft.buffer.replaceRange(0, 1, "")
        assertFalse(draft.isDirty)
        draft.buffer.replaceRange(0, 1, "Y")
        assertTrue(draft.isDirty)
        draft.buffer.replaceRange(0, 1, "L")
        assertFalse(draft.isDirty)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun prepareNotePreviewCancelsDuringEditModeTypingWithoutSnapshotAndRunsAfterIdle() = runTest {
        val initial = "# Title\nHello world"
        val counting = SnapshotCountingEngine(createNoteTextEngine(initial))
        val buffer = NoteBuffer(initialText = initial, engine = counting)
        val versions = MutableStateFlow(buffer.version)
        var preview: VersionedPreview? = null
        var prepareCalls = 0

        val job = launch {
            versions.collectLatest { version ->
                prepareNotePreview(
                    buffer = buffer,
                    mode = NoteMode.Edit,
                    version = version,
                    currentPreview = { preview },
                    onPreviewUpdate = { preview = it },
                    prepareFull = { source ->
                        prepareCalls++
                        prepareMarkdownOnCurrentThread(source, CancellationToken.NonCancellable)
                    },
                )
            }
        }
        runCurrent()

        for (i in 0 until 10) {
            advanceTimeBy(200L)
            runCurrent()
            buffer.replaceRange(buffer.length, buffer.length, "${'a' + i}")
            versions.value = buffer.version
            runCurrent()
            assertEquals(0, counting.snapshotCalls)
            assertEquals(0, prepareCalls)
            assertNull(preview)
        }

        advanceTimeBy(READ_PREVIEW_IDLE_MILLIS - 1L)
        runCurrent()
        assertEquals(0, counting.snapshotCalls)
        assertNull(preview)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, counting.snapshotCalls)
        assertEquals(1, prepareCalls)
        assertNotNull(preview)
        assertEquals(buffer.version, preview?.version)
        assertEquals(counting.rawText(), preview?.prepared?.source)

        job.cancel()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun prepareNotePreviewRunsImmediatelyInReadModeAndSkipsStaleEditVersion() = runTest {
        val initial = "# Read Mode\nBody"
        val counting = SnapshotCountingEngine(createNoteTextEngine(initial))
        val buffer = NoteBuffer(initialText = initial, engine = counting)
        var preview: VersionedPreview? = null

        val staleJob = launch {
            prepareNotePreview(
                buffer = buffer,
                mode = NoteMode.Edit,
                version = buffer.version,
                currentPreview = { preview },
                onPreviewUpdate = { preview = it },
                prepareFull = { source -> prepareMarkdownOnCurrentThread(source, CancellationToken.NonCancellable) },
            )
        }
        runCurrent()
        buffer.replaceRange(buffer.length, buffer.length, " edited")
        advanceTimeBy(READ_PREVIEW_IDLE_MILLIS)
        runCurrent()
        staleJob.join()
        assertEquals(0, counting.snapshotCalls)
        assertNull(preview)

        prepareNotePreview(
            buffer = buffer,
            mode = NoteMode.Read,
            version = buffer.version,
            currentPreview = { preview },
            onPreviewUpdate = { preview = it },
            prepareFull = { source -> prepareMarkdownOnCurrentThread(source, CancellationToken.NonCancellable) },
        )
        assertEquals(1, counting.snapshotCalls)
        assertNotNull(preview)
        assertEquals(buffer.version, preview?.version)
        assertEquals(counting.rawText(), preview?.prepared?.source)
    }
}

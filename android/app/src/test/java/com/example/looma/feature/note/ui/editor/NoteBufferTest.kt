package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange
import com.example.looma.feature.note.domain.MarkdownCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

internal class FakeEditorBinding : EditorBinding {
    var beforeExternalEditCount = 0
    val appliedSelections = mutableListOf<TextRange>()
    var undoCalls = 0
    var redoCalls = 0
    var undoResult = false
    var redoResult = false
    var onUndo: (() -> Unit)? = null
    var onRedo: (() -> Unit)? = null

    override fun beforeExternalEdit() {
        beforeExternalEditCount++
    }

    override fun applySelection(range: TextRange) {
        appliedSelections += range
    }

    override fun undo(): Boolean {
        undoCalls++
        onUndo?.invoke()
        return undoResult
    }

    override fun redo(): Boolean {
        redoCalls++
        onRedo?.invoke()
        return redoResult
    }
}

class NoteBufferTest {

    @Test
    fun initialAndUpdatedSelectionsAreClampedToContentBounds() {
        val buffer = NoteBuffer(initialText = "abc", initialSelection = TextRange(0, 99))
        assertEquals(TextRange(0, 3), buffer.selection)

        buffer.setSelection(TextRange(1, 50))
        assertEquals(TextRange(1, 3), buffer.selection)

        buffer.onSelectionChanged(TextRange(10, 0))
        assertEquals(TextRange(3, 0), buffer.selection)

        buffer.replaceRange(start = 10, end = 1, replacement = "XY")
        assertEquals("aXY", buffer.snapshot())
        assertEquals(TextRange(3, 3), buffer.selection)
    }

    @Test
    fun snapshotCachesTextPerVersion() {
        val buffer = NoteBuffer(initialText = "hello")
        val initialFirst = buffer.snapshot()
        val initialSecond = buffer.snapshot()
        assertSame(initialFirst, initialSecond)
        assertEquals(0L, buffer.version)

        buffer.replaceRange(5, 5, " world")
        assertEquals(1L, buffer.version)
        val updatedFirst = buffer.snapshot()
        val updatedSecond = buffer.snapshot()
        assertEquals("hello world", updatedFirst)
        assertSame(updatedFirst, updatedSecond)
    }

    @Test
    fun programmaticReplaceInsertAndApplyUpdateContentVersionAndSelection() {
        val buffer = NoteBuffer(initialText = "hello", initialSelection = TextRange(0, 5))

        val initialVersion = buffer.version
        buffer.apply(MarkdownCommand.Bold)
        assertEquals("**hello**", buffer.snapshot())
        assertEquals(TextRange(2, 7), buffer.selection)
        val afterBoldVersion = buffer.version
        assertTrue(afterBoldVersion > initialVersion)
        assertFalse(buffer.isEmpty)

        buffer.setSelection(TextRange(2, 7))
        buffer.insertAtSelection("world")
        assertEquals("**world**", buffer.snapshot())
        assertEquals(TextRange(7, 7), buffer.selection)
        assertTrue(buffer.version > afterBoldVersion)

        buffer.replaceRange(0, buffer.length, "")
        assertEquals("", buffer.snapshot())
        assertTrue(buffer.isEmpty)
        assertEquals(TextRange(0, 0), buffer.selection)
    }

    @Test
    fun undoAndRedoRestoreContentAndTrackAvailability() {
        val buffer = NoteBuffer(initialText = "start")
        assertFalse(buffer.canUndo)
        assertFalse(buffer.canRedo)

        buffer.undo()
        buffer.redo()
        assertEquals("start", buffer.snapshot())
        assertEquals(0L, buffer.version)

        buffer.replaceRange(5, 5, " end")
        assertEquals("start end", buffer.snapshot())
        assertTrue(buffer.canUndo)
        assertFalse(buffer.canRedo)

        buffer.undo()
        assertEquals("start", buffer.snapshot())
        assertTrue(buffer.canRedo)

        buffer.redo()
        assertEquals("start end", buffer.snapshot())
        assertTrue(buffer.canUndo)
        assertFalse(buffer.canRedo)
    }

    @Test
    fun editorBindingReceivesExternalEditNotificationsAndDelegatesUndoRedo() {
        val binding = FakeEditorBinding()
        val buffer = NoteBuffer(initialText = "abc").apply {
            this.binding = binding
        }

        buffer.setSelection(TextRange(0, 10))
        assertEquals(listOf(TextRange(0, 3)), binding.appliedSelections)

        buffer.replaceRange(3, 3, "d")
        assertEquals(1, binding.beforeExternalEditCount)
        assertEquals(TextRange(4, 4), binding.appliedSelections.last())

        binding.undoResult = true
        binding.onUndo = { buffer.content.undo() }
        buffer.undo()
        assertEquals(1, binding.undoCalls)
        assertEquals("abc", buffer.snapshot())

        binding.redoResult = false
        buffer.redo()
        assertEquals(1, binding.redoCalls)
        assertEquals("abcd", buffer.snapshot())
    }
}

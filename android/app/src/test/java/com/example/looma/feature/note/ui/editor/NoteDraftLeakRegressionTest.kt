package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange
import com.example.looma.core.model.NoteRevision
import com.example.looma.feature.note.ui.NoteDraft
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoteDraftLeakRegressionTest {

    private class RecordingEditorBinding : EditorBinding {
        var beforeExternalEditCalls = 0

        override fun beforeExternalEdit() {
            beforeExternalEditCalls++
        }

        override fun applySelection(range: TextRange) = Unit

        override fun undo(): Boolean = false

        override fun redo(): Boolean = false
    }

    @Before
    fun requireReproFlag() {
        assumeTrue("set LOOMA_REPRO_BUGS=1 to run bug reproduction tests", System.getenv("LOOMA_REPRO_BUGS") == "1")
    }

    @Test
    fun replaceFromDiskUnbindsPreviousBuffer() {
        val draft = NoteDraft()
        val oldBuffer = draft.buffer
        oldBuffer.binding = RecordingEditorBinding()

        val content = "new content"
        draft.replaceFromDisk(content, NoteRevision.of(content.toByteArray()))

        assertNotSame(oldBuffer, draft.buffer)
        assertNull("replaced buffer still holds its old EditorBinding", oldBuffer.binding)
    }

    @Test
    fun replacedBufferNoLongerNotifiesPreviousBinding() {
        val draft = NoteDraft()
        val oldBuffer = draft.buffer
        val binding = RecordingEditorBinding()
        oldBuffer.binding = binding

        val content = "new content"
        draft.replaceFromDisk(content, NoteRevision.of(content.toByteArray()))

        oldBuffer.replaceRange(0, 0, "x")

        assertEquals("stale buffer still drives the previous EditorBinding", 0, binding.beforeExternalEditCalls)
    }

    @Test
    fun replacementBufferStartsUnboundAndPublishesMutations() = runTest {
        val draft = NoteDraft()
        val oldBuffer = draft.buffer
        val content = "new content"
        draft.replaceFromDisk(content, NoteRevision.of(content.toByteArray()))

        val newBuffer = draft.buffer
        assertNull(newBuffer.binding)
        assertEquals(content, newBuffer.snapshot())

        val collected = mutableListOf<Long>()
        val job = launch { draft.mutations.collect { collected += it } }
        runCurrent()

        newBuffer.replaceRange(newBuffer.length, newBuffer.length, "!")
        advanceUntilIdle()
        job.cancel()

        assertEquals("new content!", draft.content)
        assertEquals(listOf(newBuffer.version), collected)
        assertNotSame(oldBuffer, newBuffer)
    }
}

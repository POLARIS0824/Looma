package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.Note
import com.example.looma.feature.note.ui.NoteDraft
import com.example.looma.feature.note.ui.NoteSaveProblem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class NoteDraftTest {

    private fun note(
        content: String,
        revision: NoteRevision = NoteRevision.of(content.toByteArray()),
    ) = Note(
        id = NoteId(VaultId("vault"), NotePath("note.md")),
        title = "note",
        content = content,
        modifiedAt = Instant.EPOCH,
        tags = emptySet(),
        revision = revision,
    )

    @Test
    fun isDirtyTracksEditsAndClearsWhenRevertedToBaseline() {
        val draft = NoteDraft()
        val rev1 = NoteRevision.of("hello".toByteArray())
        draft.replaceFromDisk("hello", rev1)

        assertFalse(draft.isDirty)
        assertEquals("hello", draft.content)

        draft.buffer.replaceRange(5, 5, "!")
        assertTrue(draft.isDirty)
        assertEquals("hello!", draft.content)

        draft.buffer.replaceRange(5, 6, "")
        assertFalse(draft.isDirty)
        assertEquals("hello", draft.content)
    }

    @Test
    fun unknownRevisionIsPreservedUntilMarkedWritten() {
        val draft = NoteDraft()
        assertEquals(NoteRevision.Unknown, draft.revision)
        assertFalse(draft.isDirty)

        draft.replaceFromDisk("draft", NoteRevision.Unknown)
        assertEquals(NoteRevision.Unknown, draft.revision)
        assertFalse(draft.isDirty)

        val known = NoteRevision.of("draft".toByteArray())
        draft.markWritten("draft", known)
        assertEquals(known, draft.revision)
        assertFalse(draft.isDirty)
    }

    @Test
    fun markWrittenWithStaleContentKeepsIsDirtyTrue() {
        val draft = NoteDraft()
        draft.replaceFromDisk("v1", NoteRevision.of("v1".toByteArray()))
        draft.buffer.replaceRange(0, 2, "v2")

        val rev1 = NoteRevision.of("v1".toByteArray())
        draft.markWritten("v1", rev1)

        assertTrue(draft.isDirty)
        assertEquals(rev1, draft.revision)
    }

    @Test
    fun rebaseAfterRenameUpdatesCleanDraftWithoutConflict() {
        val draft = NoteDraft()
        draft.replaceFromDisk("old content", NoteRevision.of("old content".toByteArray()), TextRange(11, 11))

        val renamed = note(content = "new")
        val problem = draft.rebaseAfterRename(renamed)

        assertNull(problem)
        assertFalse(draft.isDirty)
        assertEquals("new", draft.content)
        assertEquals(renamed.revision, draft.revision)
        assertEquals(TextRange(3, 3), draft.buffer.selection)
    }

    @Test
    fun rebaseAfterRenameWhenDirtyAndDiskRewrittenReturnsConflict() {
        val draft = NoteDraft()
        draft.replaceFromDisk("baseline", NoteRevision.of("baseline".toByteArray()))
        draft.buffer.replaceRange(0, 8, "local edit")

        val renamed = note(content = "external edit")
        val problem = draft.rebaseAfterRename(renamed)

        assertEquals(NoteSaveProblem.Conflict(renamed.revision), problem)
        assertTrue(draft.isDirty)
        assertEquals("local edit", draft.content)
        assertEquals(renamed.revision, draft.revision)
    }

    @Test
    fun rebaseAfterRenameWhenDirtyAndDiskUnchangedReturnsNull() {
        val draft = NoteDraft()
        draft.replaceFromDisk("baseline", NoteRevision.of("baseline".toByteArray()))
        draft.buffer.replaceRange(0, 8, "local edit")

        val newRevision = NoteRevision.of("baseline-renamed".toByteArray())
        val renamed = note(content = "baseline", revision = newRevision)
        val problem = draft.rebaseAfterRename(renamed)

        assertNull(problem)
        assertTrue(draft.isDirty)
        assertEquals("local edit", draft.content)
        assertEquals(newRevision, draft.revision)
    }

    @Test
    fun rapidEditsExceedingBufferCapacityDoNotDropLatestVersion() = runTest {
        val draft = NoteDraft()
        val collected = mutableListOf<Long>()
        val job = launch {
            draft.mutations.collect { collected += it }
        }
        runCurrent()

        repeat(70) {
            draft.buffer.replaceRange(draft.buffer.length, draft.buffer.length, "a")
        }
        advanceUntilIdle()
        job.cancel()

        assertEquals(70L, draft.version)
        assertEquals(draft.version, collected.lastOrNull())
    }
}

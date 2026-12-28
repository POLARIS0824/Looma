package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange
import com.example.looma.core.index.IndexChange
import com.example.looma.core.markdown.MarkdownOutline
import com.example.looma.core.model.ImageContext
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.ConflictCopy
import com.example.looma.core.note.LineEnding
import com.example.looma.core.note.Note
import com.example.looma.core.note.NoteDocument
import com.example.looma.core.note.NoteWriteMode
import com.example.looma.core.note.RelocationOutcome
import com.example.looma.feature.note.NoteStoragePort
import com.example.looma.feature.note.NoteWikiPort
import com.example.looma.feature.note.api.NoteInsertion
import com.example.looma.feature.note.api.WeaveResult
import com.example.looma.feature.note.data.NoteEditorPrefs
import com.example.looma.feature.note.domain.MarkdownCommand
import com.example.looma.feature.note.ui.NoteDraft
import com.example.looma.feature.note.ui.NoteLoad
import com.example.looma.feature.note.ui.NotePersist
import com.example.looma.feature.note.ui.NoteSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

private class RecordingEditorBinding(private val buffer: NoteBuffer) : EditorBinding {
    var beforeExternalEditCount = 0
    val appliedSelections = mutableListOf<TextRange>()

    override fun beforeExternalEdit() {
        beforeExternalEditCount++
    }

    override fun applySelection(range: TextRange) {
        appliedSelections += range
    }

    override fun undo(): Boolean = buffer.engine.undo()

    override fun redo(): Boolean = buffer.engine.redo()
}

private class FakeNoteStoragePort(
    initialContent: String,
    var failNextSave: Boolean = false,
    initialLineEnding: LineEnding = LineEnding.LF,
) : NoteStoragePort {
    private var content = initialContent
    private var revision: NoteRevision = NoteRevision.Known("rev1")
    private var lineEnding: LineEnding = initialLineEnding
    val savedLineEndings = mutableListOf<LineEnding>()

    override suspend fun document(id: NoteId, requireUtf8: Boolean): NoteDocument =
        NoteDocument(
            id = id,
            content = content,
            revision = revision,
            modifiedAt = Instant.ofEpochMilli(1000L),
            lineEnding = lineEnding,
        )

    override suspend fun save(
        id: NoteId,
        content: String,
        mode: NoteWriteMode,
        lineEnding: LineEnding,
    ): Note {
        if (failNextSave) {
            throw IOException("Simulated save failure")
        }
        savedLineEndings += lineEnding
        this.content = content
        this.lineEnding = lineEnding
        revision = NoteRevision.Known("rev2")
        return Note(
            id = id,
            title = "Note",
            content = content,
            modifiedAt = Instant.ofEpochMilli(2000L),
            tags = emptySet(),
            revision = revision,
            lineEnding = lineEnding,
        )
    }

    override suspend fun renameNote(id: NoteId, newName: String): RelocationOutcome {
        val renamed = Note(
            id = NoteId(id.vaultId, NotePath(newName)),
            title = newName,
            content = content,
            modifiedAt = Instant.ofEpochMilli(2000L),
            tags = emptySet(),
            revision = revision,
            lineEnding = lineEnding,
        )
        return RelocationOutcome(note = renamed, linksUpdated = 0, linksFailed = 0)
    }

    override suspend fun discardNote(id: NoteId, expectedRevision: NoteRevision) = Unit

    override suspend fun saveConflictCopy(
        id: NoteId,
        content: String,
        previous: ConflictCopy?,
        lineEnding: LineEnding,
    ): ConflictCopy =
        ConflictCopy(id = NoteId(id.vaultId, NotePath("conflict.md")), revision = revision)

    override suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy) = Unit

    override suspend fun imageContext(id: NoteId): ImageContext =
        throw UnsupportedOperationException("Not needed")
}

private class FakeNoteWikiPort : NoteWikiPort {
    override val changes: Flow<IndexChange> = MutableSharedFlow()

    override suspend fun wikiContext(id: NoteId): WikiContext = WikiContext.Empty
}

class NoteBufferContractTest {

    @Test
    fun replaceRangeInsertAtSelectionAndMarkdownCommandsUpdateTextAndSelection() {
        val buffer = NoteBuffer(initialText = "hello", initialSelection = TextRange(0, 5))

        buffer.apply(MarkdownCommand.Bold)
        assertEquals("**hello**", buffer.snapshot())
        assertEquals(TextRange(2, 7), buffer.selection)

        buffer.setSelection(TextRange(7, 7))
        buffer.insertAtSelection(" world")
        assertEquals("**hello world**", buffer.snapshot())
        assertEquals(TextRange(13, 13), buffer.selection)

        buffer.replaceRange(0, 2, "")
        buffer.replaceRange(buffer.length - 2, buffer.length, "")
        assertEquals("hello world", buffer.snapshot())

        buffer.setSelection(TextRange(0, 0))
        buffer.apply(MarkdownCommand.Heading2)
        assertEquals("## hello world", buffer.snapshot())
    }

    @Test
    fun contiguousSingleCharTypingCoalescesIntoSingleUndoRedoGroup() {
        val buffer = NoteBuffer(initialText = "")
        buffer.replaceRange(0, 0, "a")
        buffer.replaceRange(1, 1, "b")
        buffer.replaceRange(2, 2, "c")
        assertEquals("abc", buffer.snapshot())
        assertTrue(buffer.canUndo)

        buffer.undo()
        assertEquals("", buffer.snapshot())
        assertFalse(buffer.canUndo)
        assertTrue(buffer.canRedo)

        buffer.redo()
        assertEquals("abc", buffer.snapshot())
        assertTrue(buffer.canUndo)
        assertFalse(buffer.canRedo)
    }

    @Test
    fun isolatedUndoPreventsMergingWithPriorAndSubsequentTyping() {
        val buffer = NoteBuffer(initialText = "")
        buffer.replaceRange(0, 0, "h")
        buffer.replaceRange(1, 1, "i")
        assertEquals("hi", buffer.snapshot())

        buffer.replaceRange(2, 2, " [weave]", isolateUndo = true)
        assertEquals("hi [weave]", buffer.snapshot())

        buffer.undo()
        assertEquals("hi", buffer.snapshot())
        assertTrue(buffer.canUndo)

        buffer.redo()
        assertEquals("hi [weave]", buffer.snapshot())

        buffer.replaceRange(buffer.length, buffer.length, "!")
        assertEquals("hi [weave]!", buffer.snapshot())

        buffer.undo()
        assertEquals("hi [weave]", buffer.snapshot())

        buffer.undo()
        assertEquals("hi", buffer.snapshot())

        buffer.undo()
        assertEquals("", buffer.snapshot())
    }

    @Test
    fun editorBindingFlushesBeforeExternalEditsAndRebaseAfterRename() {
        val draft = NoteDraft()
        val initialRev = NoteRevision.Known("sha1")
        draft.replaceFromDisk("hello", initialRev)

        val binding = RecordingEditorBinding(draft.buffer)
        draft.buffer.binding = binding
        assertEquals(0, binding.beforeExternalEditCount)

        draft.buffer.replaceRange(5, 5, "!")
        assertEquals(1, binding.beforeExternalEditCount)

        draft.buffer.setSelection(TextRange(0, 6))
        draft.buffer.apply(MarkdownCommand.Italic)
        assertEquals(2, binding.beforeExternalEditCount)
        assertEquals("*hello!*", draft.content)

        draft.markWritten("*hello!*", initialRev)
        val renamedRev = NoteRevision.Known("sha2")
        val renamedNote = Note(
            id = NoteId(VaultId("v1"), NotePath("renamed.md")),
            title = "renamed",
            content = "*hello!* [[updated]]",
            modifiedAt = Instant.ofEpochMilli(2L),
            tags = emptySet(),
            revision = renamedRev,
        )
        val conflict = draft.rebaseAfterRename(renamedNote)
        assertNull(conflict)
        assertEquals(3, binding.beforeExternalEditCount)
        assertEquals("*hello!* [[updated]]", draft.content)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun weaveCommitRollbackOnSaveFailureRestoresExactTextAndPreservesPriorEdits() = runTest {
        val noteId = NoteId(VaultId("vault"), NotePath("test.md"))
        val storage = FakeNoteStoragePort(initialContent = "Base", failNextSave = true)
        val wiki = FakeNoteWikiPort()
        val prefs = MutableStateFlow(NoteEditorPrefs())

        val sessionScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        try {
            val session = NoteSession(
                scope = sessionScope,
                notes = storage,
                index = wiki,
                prefs = prefs,
                initialId = noteId,
                isNewNote = false,
            )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { session.uiState.collect {} }
            advanceUntilIdle()
            assertEquals("Base", session.buffer.snapshot())
            assertEquals(NoteLoad.Ready, session.uiState.value.load)

            session.buffer.replaceRange(4, 4, " ")
            session.buffer.replaceRange(5, 5, "u")
            session.buffer.replaceRange(6, 6, "s")
            session.buffer.replaceRange(7, 7, "e")
            session.buffer.replaceRange(8, 8, "r")
            session.buffer.setSelection(TextRange(2, 6))
            runCurrent()
            assertEquals("Base user", session.buffer.snapshot())
            assertEquals(NotePersist.Dirty, session.uiState.value.persist)

            val snap = session.snapshot()
            val result = session.commit(snap, NoteInsertion(at = snap.content.length, text = "\nWeave block"))
            runCurrent()

            assertEquals(WeaveResult.SaveFailed, result)
            assertEquals("Base user", session.buffer.snapshot())
            assertEquals(TextRange(2, 6), session.buffer.selection)
        } finally {
            sessionScope.cancel()
        }
    }

    @Test
    fun noteBufferNormalizesCrlfAndLoneCrOnInitAndReplaceRange() {
        val buffer = NoteBuffer(initialText = "first\r\nsecond\rthird")
        assertEquals("first\nsecond\nthird", buffer.snapshot())
        assertFalse('\r' in buffer.snapshot())

        buffer.setSelection(TextRange(5, 5))
        buffer.replaceRange(5, 5, "\r\npasted\rline", isolateUndo = true)
        assertEquals("first\npasted\nline\nsecond\nthird", buffer.snapshot())
        assertEquals(TextRange(17, 17), buffer.selection)
        assertFalse('\r' in buffer.snapshot())

        buffer.undo()
        assertEquals("first\nsecond\nthird", buffer.snapshot())
        buffer.redo()
        assertEquals("first\npasted\nline\nsecond\nthird", buffer.snapshot())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun noteSessionLoadsCrlfCleanlyPreservesLineEndingOnSaveAndResolvesAnchorsAndOutline() = runTest {
        val noteId = NoteId(VaultId("vault"), NotePath("crlf.md"))
        val normalized = "# Heading\n\nBody paragraph\n## Subheading\nMore text"
        val storage = FakeNoteStoragePort(
            initialContent = normalized,
            initialLineEnding = LineEnding.CRLF,
        )
        val wiki = FakeNoteWikiPort()
        val prefs = MutableStateFlow(NoteEditorPrefs())
        val anchor = PassageAnchor(revision = "rev1", start = 11, end = 25)

        val sessionScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        try {
            val session = NoteSession(
                scope = sessionScope,
                notes = storage,
                index = wiki,
                prefs = prefs,
                initialId = noteId,
                isNewNote = false,
                passage = anchor,
            )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { session.uiState.collect {} }
            advanceUntilIdle()

            assertEquals(NoteLoad.Ready, session.uiState.value.load)
            assertEquals(NotePersist.Clean, session.uiState.value.persist)
            assertEquals(11, session.uiState.value.passageStart)
            assertEquals(normalized, session.buffer.snapshot())
            assertEquals(
                listOf("Heading", "Subheading"),
                MarkdownOutline.headings(session.buffer.snapshot()).map { it.title },
            )

            session.buffer.replaceRange(normalized.length, normalized.length, "\r\nExtra")
            runCurrent()
            assertEquals(NotePersist.Dirty, session.uiState.value.persist)
            assertFalse('\r' in session.buffer.snapshot())

            session.retrySave()
            advanceUntilIdle()

            assertEquals(NotePersist.Clean, session.uiState.value.persist)
            assertEquals(listOf(LineEnding.CRLF), storage.savedLineEndings)
        } finally {
            sessionScope.cancel()
        }
    }
}

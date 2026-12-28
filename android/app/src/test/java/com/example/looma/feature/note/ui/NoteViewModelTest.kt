package com.example.looma.feature.note.ui

import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.LineEnding
import com.example.looma.core.note.Note
import com.example.looma.core.note.NoteChangedExternallyException
import com.example.looma.core.note.NoteWriteMode
import com.example.looma.core.note.VaultFileException
import com.example.looma.core.note.VaultFileFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.PickedMedia
import com.example.looma.feature.note.FakeImageInserter
import com.example.looma.feature.note.FakeNoteIndex
import com.example.looma.feature.note.FakeNoteStore
import com.example.looma.feature.note.NoteStoragePort
import com.example.looma.feature.note.api.NoteInsertion
import com.example.looma.feature.note.api.NoteSnapshot
import com.example.looma.feature.note.api.WeaveResult
import com.example.looma.feature.note.data.NoteEditorPrefs
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class NoteViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val vaultId = VaultId("vault-a")
    private val noteA = NoteId(vaultId, NotePath("notes/Alpha.md"))
    private val newNoteId = NoteId(vaultId, NotePath("notes/Untitled.md"))

    private lateinit var store: FakeNoteStore
    private lateinit var index: FakeNoteIndex
    private lateinit var prefsFlow: MutableStateFlow<NoteEditorPrefs>
    private lateinit var images: FakeImageInserter

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        store = FakeNoteStore()
        index = FakeNoteIndex()
        prefsFlow = MutableStateFlow(NoteEditorPrefs())
        images = FakeImageInserter()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.createViewModel(
        id: NoteId = noteA,
        notes: NoteStoragePort = store,
        isNewNote: Boolean = false,
        passage: PassageAnchor? = null,
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        onMoved: (NoteId, NoteId) -> Unit = { _, _ -> },
    ): NoteViewModel {
        val vm = NoteViewModel(
            notes = notes,
            index = index,
            prefs = prefsFlow,
            images = images,
            initialId = id,
            isNewNote = isNewNote,
            passage = passage,
            savedStateHandle = savedStateHandle,
            onMoved = onMoved,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect {}
        }
        return vm
    }

    // 1. NoteLoad 6 states + retry

    @Test
    fun loadTransitionsFromLoadingToReady() = runTest(testDispatcher) {
        store.seed(noteA, "Hello")
        val vm = createViewModel()

        assertEquals(NoteLoad.Loading, vm.uiState.value.load)
        advanceUntilIdle()

        assertEquals(NoteLoad.Ready, vm.uiState.value.load)
        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
        assertEquals("Hello", vm.buffer.snapshot())
    }

    @Test
    fun loadTransitionsToReadOnlyOnUnsupportedEncoding() = runTest(testDispatcher) {
        store.seedUnsupportedEncoding(noteA, preview = "fallback preview")
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(NoteLoad.ReadOnly("fallback preview"), vm.uiState.value.load)
    }

    @Test
    fun loadTransitionsToTooLargeOnNoteTooLarge() = runTest(testDispatcher) {
        store.seedTooLarge(noteA)
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(NoteLoad.TooLarge, vm.uiState.value.load)
    }

    @Test
    fun loadTransitionsToMissingWhenFileNotFound() = runTest(testDispatcher) {
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(NoteLoad.Missing, vm.uiState.value.load)
    }

    @Test
    fun loadTransitionsToFailedOnIoErrorAndRetries() = runTest(testDispatcher) {
        store.seed(noteA, "Recovered")
        store.documentError = IOException("disk error")
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(NoteLoad.Failed, vm.uiState.value.load)

        store.documentError = null
        vm.load()
        advanceUntilIdle()

        assertEquals(NoteLoad.Ready, vm.uiState.value.load)
        assertEquals("Recovered", vm.buffer.snapshot())
    }

    // 2. NotePersist transitions & conflict copy

    @Test
    fun editMarksDirtyAndRevertingToBaselineRestoresClean() = runTest(testDispatcher) {
        store.seed(noteA, "Base")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.buffer.replaceRange(4, 4, "!", TextRange(5))
        runCurrent()
        assertEquals(NotePersist.Dirty, vm.uiState.value.persist)

        vm.buffer.replaceRange(4, 5, "", TextRange(4))
        runCurrent()
        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
    }

    @Test
    fun debouncedSaveTransitionsDirtyToSavingToClean() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.buffer.replaceRange(4, 4, " edited", TextRange(11))
        runCurrent()
        assertEquals(NotePersist.Dirty, vm.uiState.value.persist)

        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()

        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
        assertEquals("Init edited", store.contentOf(noteA))
    }

    @Test
    fun saveFailureCreatesConflictCopyAndTransitionsToSaveFailed() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        store.saveError = IOException("write failed")
        vm.buffer.replaceRange(4, 4, " edit", TextRange(9))
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()

        assertEquals(NotePersist.SaveFailed, vm.uiState.value.persist)
        val copyPath = vm.uiState.value.conflictCopy
        assertNotNull(copyPath)
        assertEquals("Init edit", store.conflictCopies[NoteId(vaultId, copyPath!!)])
    }

    @Test
    fun versionConflictCreatesConflictCopyAndPausesAutoSave() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        store.setExternalContent(noteA, "External")
        vm.buffer.replaceRange(4, 4, " local", TextRange(10))
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()

        assertEquals(NotePersist.Conflict, vm.uiState.value.persist)
        assertTrue(vm.uiState.value.isConflict)
        val copyPath = vm.uiState.value.conflictCopy
        assertNotNull(copyPath)
        val copyId = NoteId(vaultId, copyPath!!)
        assertEquals("Init local", store.conflictCopies[copyId])

        val callsBefore = store.saveCalls.size
        vm.buffer.replaceRange(10, 10, " more", TextRange(15))
        advanceTimeBy(SaveScheduler.MAX_WAIT_MILLIS)
        runCurrent()

        assertEquals(callsBefore, store.saveCalls.size)
        assertEquals("Init local more", store.conflictCopies[copyId])
    }

    @Test
    fun overwriteWritesDraftAndDiscardsConflictCopy() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        store.setExternalContent(noteA, "External")
        vm.buffer.replaceRange(4, 4, " local", TextRange(10))
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()
        assertEquals(NotePersist.Conflict, vm.uiState.value.persist)

        vm.overwrite()
        advanceUntilIdle()

        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
        assertEquals("Init local", store.contentOf(noteA))
        assertFalse(store.conflictCopies.containsKey(noteA))
        assertTrue(store.discardedCopies.isNotEmpty())
    }

    @Test
    fun reloadFromDiskAcceptsDiskVersionAndDiscardsConflictCopy() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        store.setExternalContent(noteA, "External")
        vm.buffer.replaceRange(4, 4, " local", TextRange(10))
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()
        assertEquals(NotePersist.Conflict, vm.uiState.value.persist)

        vm.reloadFromDisk()
        advanceUntilIdle()

        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
        assertEquals("External", vm.buffer.snapshot())
        assertFalse(store.conflictCopies.containsKey(noteA))
    }

    // 3. NoteLeave

    @Test
    fun requestLeaveWhenCleanLeavesImmediately() = runTest(testDispatcher) {
        store.seed(noteA, "Clean")
        val vm = createViewModel()
        advanceUntilIdle()

        var focusCleared = false
        var left = false
        vm.requestLeave(clearFocus = { focusCleared = true }, onLeft = { left = true })
        advanceUntilIdle()

        assertTrue(focusCleared)
        assertTrue(left)
        assertEquals(NoteLeave.Left, vm.uiState.value.leave)
    }

    @Test
    fun requestLeaveWhenSaveFailsTransitionsToBlockedAndDismissReturnsToIdle() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        store.saveError = IOException("fail")
        vm.buffer.replaceRange(4, 4, " edit", TextRange(9))
        runCurrent()

        var left = false
        vm.requestLeave(clearFocus = {}, onLeft = { left = true })
        advanceUntilIdle()

        assertFalse(left)
        assertEquals(NoteLeave.Blocked, vm.uiState.value.leave)

        vm.dismissLeaveBlocked()
        runCurrent()
        assertEquals(NoteLeave.Idle, vm.uiState.value.leave)
    }

    @Test
    fun saveThenLeaveSavesAndLeaves() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        store.saveError = IOException("transient")
        vm.buffer.replaceRange(4, 4, " edit", TextRange(9))
        vm.requestLeave(clearFocus = {}, onLeft = {})
        advanceUntilIdle()
        assertEquals(NoteLeave.Blocked, vm.uiState.value.leave)

        store.saveError = null
        var left = false
        vm.saveThenLeave(force = false, onLeft = { left = true })
        advanceUntilIdle()

        assertTrue(left)
        assertEquals(NoteLeave.Left, vm.uiState.value.leave)
        assertEquals("Init edit", store.contentOf(noteA))
    }

    @Test
    fun discardAndLeaveAdvancesEpochAndDiscardsPendingWrites() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        store.saveError = IOException("fail")
        vm.buffer.replaceRange(4, 4, " unsaved", TextRange(12))
        vm.requestLeave(clearFocus = {}, onLeft = {})
        advanceUntilIdle()
        assertEquals(NoteLeave.Blocked, vm.uiState.value.leave)

        store.saveError = null
        val savesBefore = store.saveCalls.size
        var left = false
        vm.discardAndLeave(onLeft = { left = true })
        advanceUntilIdle()

        assertTrue(left)
        assertEquals(NoteLeave.Left, vm.uiState.value.leave)
        assertEquals(savesBefore, store.saveCalls.size)
        assertEquals("Init", store.contentOf(noteA))
    }

    // 4. New note empty handling

    @Test
    fun leavingEmptyNewNoteWithKeepEmptyFalseDeletesFile() = runTest(testDispatcher) {
        prefsFlow.value = NoteEditorPrefs(keepEmptyNotes = false)
        store.seed(newNoteId, "")
        val vm = createViewModel(id = newNoteId, isNewNote = true)
        advanceUntilIdle()

        var left = false
        vm.requestLeave(clearFocus = {}, onLeft = { left = true })
        advanceUntilIdle()

        assertTrue(left)
        assertTrue(newNoteId in store.discardedNotes)
        assertFalse(store.exists(newNoteId))
    }

    @Test
    fun leavingEmptyNewNoteWithKeepEmptyTrueKeepsFile() = runTest(testDispatcher) {
        prefsFlow.value = NoteEditorPrefs(keepEmptyNotes = true)
        store.seed(newNoteId, "")
        val vm = createViewModel(id = newNoteId, isNewNote = true)
        advanceUntilIdle()

        var left = false
        vm.requestLeave(clearFocus = {}, onLeft = { left = true })
        advanceUntilIdle()

        assertTrue(left)
        assertFalse(newNoteId in store.discardedNotes)
        assertTrue(store.exists(newNoteId))
    }

    @Test
    fun leavingWhitespaceOnlyNewNoteSavesContent() = runTest(testDispatcher) {
        prefsFlow.value = NoteEditorPrefs(keepEmptyNotes = false)
        store.seed(newNoteId, "")
        val vm = createViewModel(id = newNoteId, isNewNote = true)
        advanceUntilIdle()

        vm.buffer.replaceRange(0, 0, "   ", TextRange(3))
        var left = false
        vm.requestLeave(clearFocus = {}, onLeft = { left = true })
        advanceUntilIdle()

        assertTrue(left)
        assertFalse(newNoteId in store.discardedNotes)
        assertEquals("   ", store.contentOf(newNoteId))
    }

    // 5. commitTitle

    @Test
    fun commitTitleRenamesNoteInvokesOnMovedAndUpdatesSavedStateHandle() = runTest(testDispatcher) {
        store.seed(noteA, "Body")
        val savedState = SavedStateHandle()
        val moved = mutableListOf<Pair<NoteId, NoteId>>()
        val vm = createViewModel(savedStateHandle = savedState, onMoved = { from, to -> moved += from to to })
        advanceUntilIdle()

        vm.commitTitle("Beta")
        advanceUntilIdle()

        val expectedNewId = NoteId(vaultId, NotePath("notes/Beta.md"))
        assertEquals(expectedNewId, vm.currentNoteId)
        assertEquals(listOf(noteA to expectedNewId), moved)
        assertEquals("notes/Beta.md", savedState.get<String>("current_note_path"))
    }

    @Test
    fun commitTitleRejectedWhenSaveFailedOrConflict() = runTest(testDispatcher) {
        store.seed(noteA, "Body")
        val vm = createViewModel()
        advanceUntilIdle()

        store.saveError = IOException("fail")
        vm.buffer.replaceRange(4, 4, "!", TextRange(5))
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()
        assertEquals(NotePersist.SaveFailed, vm.uiState.value.persist)

        vm.commitTitle("Beta")
        advanceUntilIdle()

        assertEquals(noteA, vm.currentNoteId)
        assertTrue(store.renameCalls.isEmpty())
        assertTrue(vm.uiState.value.notices.any { it is NoteNotice.TitleFailed })
    }

    @Test
    fun commitTitleRebasesCleanDraftWithRewrittenLinks() = runTest(testDispatcher) {
        store.seed(noteA, "[[Old]]")
        store.renameRewritesContent = { _, _ -> "[[New]]" }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.commitTitle("Beta")
        advanceUntilIdle()

        assertEquals("[[New]]", vm.buffer.snapshot())
        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
    }

    @Test
    fun commitTitleRebasesDirtyDraftToConflictWhenBodyRewritten() = runTest(testDispatcher) {
        store.seed(noteA, "[[Old]]")
        store.renameRewritesContent = { _, _ -> "[[New]]" }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.buffer.replaceRange(7, 7, " edit", TextRange(12))
        runCurrent()
        assertEquals(NotePersist.Dirty, vm.uiState.value.persist)

        vm.commitTitle("Beta")
        advanceUntilIdle()

        assertEquals(NotePersist.Conflict, vm.uiState.value.persist)
        assertTrue(vm.uiState.value.isConflict)
    }

    @Test
    fun commitTitleRebasesDirtyDraftPreservingDirtyWhenBodyUnchanged() = runTest(testDispatcher) {
        store.seed(noteA, "Original")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.buffer.replaceRange(8, 8, " edit", TextRange(13))
        runCurrent()
        assertEquals(NotePersist.Dirty, vm.uiState.value.persist)

        vm.commitTitle("Beta")
        runCurrent()

        assertEquals(NoteId(vaultId, NotePath("notes/Beta.md")), vm.currentNoteId)
        assertEquals("Original edit", vm.buffer.snapshot())
        assertEquals(NotePersist.Dirty, vm.uiState.value.persist)
    }

    @Test
    fun commitTitleSupportsCaseOnlyRename() = runTest(testDispatcher) {
        store.seed(noteA, "Body")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.commitTitle("alpha")
        advanceUntilIdle()

        assertEquals(NoteId(vaultId, NotePath("notes/alpha.md")), vm.currentNoteId)
    }

    @Test
    fun requestLeaveWaitsForPendingTitleCommit() = runTest(testDispatcher) {
        store.seed(noteA, "Body")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.commitTitle("Beta")
        var left = false
        vm.requestLeave(clearFocus = {}, onLeft = { left = true })
        advanceUntilIdle()

        assertTrue(left)
        assertEquals(NoteId(vaultId, NotePath("notes/Beta.md")), vm.currentNoteId)
    }

    // 6. onStart & onBackground

    @Test
    fun onStartRefreshesSilentlyWhenCleanAndDiskChanged() = runTest(testDispatcher) {
        store.seed(noteA, "Initial")
        val vm = createViewModel()
        advanceUntilIdle()

        store.setExternalContent(noteA, "Synced from cloud")
        vm.onStart()
        advanceUntilIdle()

        assertEquals("Synced from cloud", vm.buffer.snapshot())
        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
    }

    @Test
    fun onStartPreservesLocalEditsWhenDirty() = runTest(testDispatcher) {
        store.seed(noteA, "Initial")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.buffer.replaceRange(7, 7, " local", TextRange(13))
        store.setExternalContent(noteA, "Synced from cloud")
        vm.onStart()
        runCurrent()

        assertEquals("Initial local", vm.buffer.snapshot())
        assertEquals(NotePersist.Dirty, vm.uiState.value.persist)
    }

    @Test
    fun onBackgroundSavesDirtyDraftImmediately() = runTest(testDispatcher) {
        store.seed(noteA, "Initial")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.buffer.replaceRange(7, 7, " bg", TextRange(10))
        vm.onBackground()
        advanceUntilIdle()

        assertEquals("Initial bg", store.contentOf(noteA))
        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
    }

    // 7. Two-phase NoteWeaveHost

    @Test
    fun weaveCommitAppliesInsertionAndSaves() = runTest(testDispatcher) {
        store.seed(noteA, "Hello")
        val vm = createViewModel()
        advanceUntilIdle()

        val snap = vm.snapshot()
        val result = vm.commit(snap, NoteInsertion(at = 5, text = " World"))
        advanceUntilIdle()

        assertEquals(WeaveResult.Applied, result)
        assertEquals("Hello World", vm.buffer.snapshot())
        assertEquals("Hello World", store.contentOf(noteA))
    }

    @Test
    fun weaveCommitReturnsStaleWhenDraftEdited() = runTest(testDispatcher) {
        store.seed(noteA, "Hello")
        val vm = createViewModel()
        advanceUntilIdle()

        val snap = vm.snapshot()
        vm.buffer.replaceRange(5, 5, "!", TextRange(6))

        val result = vm.commit(snap, NoteInsertion(at = 5, text = " World"))
        assertEquals(WeaveResult.Stale, result)
        assertEquals("Hello!", vm.buffer.snapshot())
    }

    @Test
    fun weaveCommitReturnsStaleAfterReloadEvenIfDraftVersionMatches() = runTest(testDispatcher) {
        store.seed(noteA, "Hello")
        val vm = createViewModel()
        advanceUntilIdle()

        val snap = vm.snapshot()
        store.setExternalContent(noteA, "Reloaded")
        vm.reloadFromDisk()
        advanceUntilIdle()

        val result = vm.commit(snap, NoteInsertion(at = 0, text = "Prefix "))
        assertEquals(WeaveResult.Stale, result)
        assertEquals("Reloaded", vm.buffer.snapshot())
    }

    @Test
    fun weaveCommitReturnsNotReadyWhenNotLoadedOrInConflict() = runTest(testDispatcher) {
        val vm = createViewModel()
        advanceUntilIdle()
        assertEquals(NoteLoad.Missing, vm.uiState.value.load)

        val result = vm.commit(
            NoteSnapshot(content = "", draftVersion = 0L),
            NoteInsertion(at = 0, text = "x"),
        )
        assertEquals(WeaveResult.NotReady, result)
    }

    @Test
    fun weaveCommitRollsBackWithoutUndoEntryOnSaveFailure() = runTest(testDispatcher) {
        store.seed(noteA, "Hello")
        val vm = createViewModel()
        advanceUntilIdle()

        val snap = vm.snapshot()
        store.saveError = IOException("disk full")

        val result = vm.commit(snap, NoteInsertion(at = 5, text = " World"))
        advanceUntilIdle()

        assertEquals(WeaveResult.SaveFailed, result)
        assertEquals("Hello", vm.buffer.snapshot())
        assertFalse(vm.buffer.canUndo)
    }

    // 8. Two-phase insertImage

    @Test
    fun insertImageSuspendsOutsideWriteQueueWithoutBlockingSave() = runTest(testDispatcher) {
        store.seed(noteA, "Body")
        val vm = createViewModel()
        advanceUntilIdle()

        images.autoComplete = false
        vm.insertImage(PickedMedia(bytes = byteArrayOf(1, 2, 3), displayName = "photo.png", mimeType = "image/png"))
        runCurrent()
        assertTrue(vm.uiState.value.isInsertingImage)

        vm.buffer.replaceRange(4, 4, " edited", TextRange(11))
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()
        assertEquals("Body edited", store.contentOf(noteA))

        images.completeLatest(ImageInsertResult.Inserted("![alt](photo.png)"))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isInsertingImage)
        assertTrue(vm.buffer.snapshot().contains("![alt](photo.png)"))
    }

    @Test
    fun insertImageAfterRenameLandsOnCurrentNote() = runTest(testDispatcher) {
        store.seed(noteA, "Body")
        val vm = createViewModel()
        advanceUntilIdle()

        images.autoComplete = false
        vm.insertImage(PickedMedia(bytes = byteArrayOf(1, 2, 3), displayName = "photo.png", mimeType = "image/png"))
        runCurrent()

        vm.commitTitle("Renamed")
        advanceUntilIdle()
        val renamedId = NoteId(vaultId, NotePath("notes/Renamed.md"))
        assertEquals(renamedId, vm.currentNoteId)

        images.completeLatest(ImageInsertResult.Inserted("![img](pic.png)"))
        advanceUntilIdle()

        assertTrue(vm.buffer.snapshot().contains("![img](pic.png)"))
        assertEquals(renamedId, vm.currentNoteId)
    }

    // 9. PassageAnchor & read-mode checkbox toggle

    @Test
    fun passageAnchorMatchSetsPassageStartWithoutNotice() = runTest(testDispatcher) {
        val content = "Line 1\nLine 2\nLine 3"
        val rev = FakeNoteStore.revisionFor(content)
        store.seed(noteA, content, rev)
        val anchor = PassageAnchor(revision = (rev as NoteRevision.Known).sha256, start = 7, end = 13)

        val vm = createViewModel(passage = anchor)
        advanceUntilIdle()

        assertEquals(7, vm.uiState.value.passageStart)
        assertFalse(vm.uiState.value.notices.contains(NoteNotice.PassageChanged))
    }

    @Test
    fun passageAnchorMismatchEmitsPassageChangedNotice() = runTest(testDispatcher) {
        store.seed(noteA, "Updated content")
        val anchor = PassageAnchor(revision = "stale-rev", start = 5, end = 10)

        val vm = createViewModel(passage = anchor)
        advanceUntilIdle()

        assertNull(vm.uiState.value.passageStart)
        assertTrue(vm.uiState.value.notices.contains(NoteNotice.PassageChanged))
    }

    @Test
    fun readModeCheckboxToggleMarksDirtyAndSaves() = runTest(testDispatcher) {
        store.seed(noteA, "- [ ] Task")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.buffer.replaceRange(
            start = 2,
            end = 5,
            replacement = "[x]",
            newSelection = vm.buffer.selection,
        )
        runCurrent()

        assertEquals("- [x] Task", vm.buffer.snapshot())
        assertEquals(NotePersist.Dirty, vm.uiState.value.persist)

        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()

        assertEquals("- [x] Task", store.contentOf(noteA))
        assertEquals(NotePersist.Clean, vm.uiState.value.persist)
    }

    @Test
    fun prepareToOpenLinkedNoteWaitsForSaveBeforeOpeningNextViewModel() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val saveGate = CompletableDeferred<Unit>()
        val gatedStore = object : NoteStoragePort by store {
            override suspend fun save(
                id: NoteId,
                content: String,
                mode: NoteWriteMode,
                lineEnding: LineEnding,
            ): Note {
                saveGate.await()
                return store.save(id, content, mode, lineEnding)
            }
        }
        val vm1 = createViewModel(notes = gatedStore)
        advanceUntilIdle()

        vm1.buffer.replaceRange(4, 4, " edit", TextRange(9))
        runCurrent()

        var opened = false
        var vm2: NoteViewModel? = null
        vm1.prepareToOpenLinkedNote {
            opened = true
            vm2 = createViewModel()
        }
        runCurrent()

        assertFalse("Should not open target before pending save completes", opened)
        saveGate.complete(Unit)
        advanceUntilIdle()

        assertTrue(opened)
        assertEquals("Init edit", store.contentOf(noteA))
        val second = vm2!!
        assertEquals("Init edit", second.buffer.snapshot())

        second.buffer.replaceRange(9, 9, " next", TextRange(14))
        advanceTimeBy(SaveScheduler.DEBOUNCE_MILLIS)
        runCurrent()

        assertEquals(NotePersist.Clean, second.uiState.value.persist)
        assertTrue(store.conflictCopies.isEmpty())
    }

    @Test
    fun prepareToOpenLinkedNoteBlocksNavigationWhenSaveFails() = runTest(testDispatcher) {
        store.seed(noteA, "Init")
        val vm = createViewModel()
        advanceUntilIdle()

        store.saveError = IOException("disk full")
        vm.buffer.replaceRange(4, 4, " unsaved", TextRange(12))
        runCurrent()

        var opened = false
        vm.prepareToOpenLinkedNote { opened = true }
        advanceUntilIdle()

        assertFalse("Should not open target when save fails", opened)
        assertEquals(NotePersist.SaveFailed, vm.uiState.value.persist)
    }
}

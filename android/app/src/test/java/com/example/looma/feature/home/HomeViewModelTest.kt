package com.example.looma.feature.home

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.NoteSort
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class HomeViewModelTest {
    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var vaults: VaultRepository
    private lateinit var indexStore: IndexStore
    private lateinit var noteStore: NoteStore
    private lateinit var noteIndex: NoteIndex

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        context = app
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        db = Room.inMemoryDatabaseBuilder(context, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-home-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        val storage = VaultStorageAccess(context)
        vaults = VaultRepository(context, storage, scope)
        runBlocking {
            assertNull(vaults.connect(vaultDir))
        }
        val files = NoteFiles()
        indexStore = IndexStore(db, files)
        noteStore = NoteStore(vaults, indexStore)
        noteIndex = NoteIndex(indexStore, files, vaults, noteStore, scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        vaultDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private suspend fun withViewModel(block: suspend (HomeViewModel) -> Unit) {
        val vm = HomeViewModel(noteStore, noteIndex)
        val collector = scope.launch { vm.uiState.collect {} }
        try {
            block(vm)
        } finally {
            collector.cancel()
        }
    }

    private suspend fun selectNote(vm: HomeViewModel, id: NoteId) {
        vm.onNoteLongClick(id)
        withTimeout(5_000) {
            vm.uiState.first {
                val selection = it.selection
                selection is HomeSelection.Notes && id in selection.ids
            }
        }
    }

    private suspend fun selectFolder(vm: HomeViewModel, folder: VaultFolder) {
        vm.onFolderLongClick(folder)
        withTimeout(5_000) {
            vm.uiState.first { it.selection == HomeSelection.Folder(folder) }
        }
    }

    @Test
    fun refreshLoadsNotesBecomesReadyAndSupportsFolderNavigationAndSort() = runBlocking {
        File(vaultDir, "b.md").writeText("# Beta")
        File(vaultDir, "work").mkdirs()
        File(vaultDir, "work/a.md").writeText("# Alpha")

        withViewModel { vm ->
            vm.refresh()
            assertTrue(withTimeout(5_000) { vm.isReady.first { it } })

            val loaded = withTimeout(5_000) {
                vm.uiState.first { !it.isLoading && it.files.folders.size == 1 && it.files.notes.size == 1 }
            }
            assertEquals(vaultDir.name, loaded.vaultName)
            assertEquals(HomeTopBarMode.Root, loaded.topBarMode)
            assertEquals(listOf("work"), loaded.files.folders.map { it.name })

            vm.openFolder(FolderPath("work"))
            val inWork = withTimeout(5_000) { vm.uiState.first { it.files.path == FolderPath("work") } }
            assertEquals(HomeTopBarMode.Folder, inWork.topBarMode)
            assertEquals(listOf("work/a.md"), inWork.files.notes.map { it.id.path.relativePath })

            vm.navigateUp()
            val backRoot = withTimeout(5_000) { vm.uiState.first { it.files.isAtRoot } }
            assertEquals(HomeTopBarMode.Root, backRoot.topBarMode)

            vm.toggleLayout()
            vm.setSort(NoteSort.TITLE)
            val updated = withTimeout(5_000) { vm.uiState.first { !it.isGridMode && it.sort == NoteSort.TITLE } }
            assertFalse(updated.isGridMode)
            assertEquals(NoteSort.TITLE, updated.sort)
        }
    }

    @Test
    fun refreshFailureWhenVaultUnavailableSetsLoadFailed() = runBlocking {
        Shadows.shadowOf(app).denyPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        vaults.refresh()

        withViewModel { vm ->
            vm.refresh()
            val failed = withTimeout(5_000) {
                vm.uiState.first { !it.isLoading && it.error == HomeError.LoadFailed }
            }
            assertEquals(HomeError.LoadFailed, failed.error)
        }
    }

    @Test
    fun createNoteSetsRecentRevealAndOpenClickRespectsSelectionMode() = runBlocking {
        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { !it.isLoading } }

            val createdId = vm.createNote("Daily Plan")
            assertNotNull(createdId)
            val withNote = withTimeout(5_000) {
                vm.uiState.first { state ->
                    state.files.notes.any { it.id == createdId } && state.recentReveal?.noteId == createdId
                }
            }
            assertEquals(createdId, vm.onNoteClick(createdId!!))

            vm.onRecentRevealed(withNote.recentReveal!!)
            withTimeout(5_000) { vm.uiState.first { it.recentReveal == null } }

            vm.onNoteLongClick(createdId)
            val selecting = withTimeout(5_000) { vm.uiState.first { it.topBarMode == HomeTopBarMode.Selection } }
            assertEquals(listOf(createdId), selecting.selectedNotes.map { it.id })
            assertNull(vm.onNoteClick(createdId))
            withTimeout(5_000) { vm.uiState.first { it.selection == HomeSelection.None } }
        }
    }

    @Test
    fun renameNoteValidatesEmptyNameRenamesAndUndoes() = runBlocking {
        val created = noteStore.create("Original", FolderPath.Root, "# Original\nBody")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { it.files.notes.any { n -> n.id == created.id } } }

            selectNote(vm, created.id)
            vm.startRename()
            val dialog = withTimeout(5_000) { vm.uiState.first { it.dialog is HomeFileDialog.Rename }.dialog as HomeFileDialog.Rename }

            vm.confirmRename(dialog, "   ")
            val emptyErr = withTimeout(5_000) {
                vm.uiState.first { (it.dialog as? HomeFileDialog.Rename)?.error == HomeFileError.EMPTY_NAME }
            }
            assertEquals(HomeFileError.EMPTY_NAME, (emptyErr.dialog as HomeFileDialog.Rename).error)

            vm.confirmRename(dialog, "Renamed")
            val renamedState = withTimeout(5_000) {
                vm.uiState.first {
                    it.dialog == null &&
                        it.message?.notice is HomeNotice.Renamed &&
                        it.files.notes.any { n -> n.id.path == NotePath("Renamed.md") }
                }
            }
            val undo = renamedState.message!!.undo as HomeUndo.RenameNote

            vm.undo(undo)
            val undone = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.notes.any { n -> n.id.path == NotePath("Original.md") }
                }
            }
            assertEquals(HomeNotice.Undone, undone.message?.notice)
        }
    }

    @Test
    fun startPropertiesLoadsMetadataAndDismissingIgnoresResult() = runBlocking {
        val created = noteStore.create("Stats", FolderPath.Root, "# Stats\n- [x] done\n- [ ] todo")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { it.files.notes.any { n -> n.id == created.id } } }

            selectNote(vm, created.id)
            vm.startProperties()
            val loaded = withTimeout(5_000) {
                vm.uiState.first { it.dialog is HomeFileDialog.Properties }.dialog as HomeFileDialog.Properties
            }
            assertEquals(created.id.path, loaded.properties.path)
            assertEquals(1, loaded.properties.checkboxesDone)
            assertEquals(2, loaded.properties.checkboxesTotal)

            vm.dismissDialog()
            withTimeout(5_000) { vm.uiState.first { it.dialog == null } }
        }
    }

    @Test
    fun folderCreateRenameDeleteAndUndoKeepListingSynchronized() = runBlocking {
        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { !it.isLoading } }

            vm.startNewFolder()
            withTimeout(5_000) { vm.uiState.first { it.dialog is HomeFileDialog.NewFolder } }
            vm.confirmNewFolder("Projects")
            val createdState = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.FolderCreated &&
                        it.files.folders.any { f -> f.path == FolderPath("Projects") }
                }
            }
            val deleteUndo = createdState.message!!.undo as HomeUndo.DeleteFolder

            val projectsFolder = createdState.files.folders.single { it.path == FolderPath("Projects") }
            selectFolder(vm, projectsFolder)
            vm.startFolderRename()
            withTimeout(5_000) { vm.uiState.first { it.dialog is HomeFileDialog.RenameFolder } }
            vm.confirmRenameFolder("Work")
            val renamedState = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.FolderRenamed &&
                        it.files.folders.any { f -> f.path == FolderPath("Work") }
                }
            }

            vm.undo(renamedState.message!!.undo as HomeUndo.RenameFolder)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.folders.any { f -> f.path == FolderPath("Projects") }
                }
            }

            vm.undo(deleteUndo)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.folders.none { f -> f.path == FolderPath("Projects") }
                }
            }
        }
    }

    @Test
    fun moveNotesDeleteSelectedAndUndoRestoreNotes() = runBlocking {
        val note = noteStore.create("Movable", FolderPath.Root, "# Movable")
        val targetFolder = noteStore.createFolder(FolderPath.Root, "Dest")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.notes.any { n -> n.id == note.id } &&
                        it.files.folders.any { f -> f.path == targetFolder.path }
                }
            }

            selectNote(vm, note.id)
            vm.moveSelectionTo(null)
            withTimeout(5_000) { vm.uiState.first { it.message?.notice == HomeNotice.InvalidMoveTarget } }
            vm.onMessageShown()

            vm.moveSelectionTo(targetFolder.path)
            val movedState = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Moved(1) &&
                        it.files.notes.none { n -> n.id == note.id }
                }
            }
            vm.undo(movedState.message!!.undo as HomeUndo.MoveNotes)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.notes.any { n -> n.id == note.id }
                }
            }

            selectNote(vm, note.id)
            vm.deleteSelected()
            val deletedState = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Deleted(1) &&
                        it.files.notes.none { n -> n.id == note.id }
                }
            }
            vm.undo(deletedState.message!!.undo as HomeUndo.RestoreNotes)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.notes.any { n -> n.id == note.id }
                }
            }
        }
    }

    @Test
    fun deleteNonEmptyFolderTrashesNotesAndUndoRestoresThem() = runBlocking {
        val folder = noteStore.createFolder(FolderPath.Root, "Archive")
        noteStore.create("Inside", folder.path, "# Inside")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { it.files.folders.any { f -> f.path == folder.path } } }

            selectFolder(vm, VaultFolder(folder.vaultId, folder.path))
            vm.startFolderDelete()
            val confirm = withTimeout(5_000) {
                vm.uiState.first { it.dialog is HomeFileDialog.DeleteFolder }.dialog as HomeFileDialog.DeleteFolder
            }
            assertEquals(listOf(NotePath("Archive/Inside.md")), confirm.paths)

            vm.confirmDeleteFolder()
            val deleted = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.FolderDeleted(1) &&
                        it.files.folders.none { f -> f.path == folder.path }
                }
            }
            vm.undo(deleted.message!!.undo as HomeUndo.RestoreNotes)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.folders.any { f -> f.path == folder.path }
                }
            }
        }
    }

    @Test
    fun moveFolderMovesFolderToDestinationAndUndoes() = runBlocking {
        val source = noteStore.createFolder(FolderPath.Root, "Source")
        noteStore.create("Inside", source.path, "# Inside")
        val dest = noteStore.createFolder(FolderPath.Root, "Dest")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.folders.any { f -> f.path == source.path } &&
                        it.files.folders.any { f -> f.path == dest.path }
                }
            }

            selectFolder(vm, source)
            vm.moveSelectionTo(dest.path)
            val moved = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.FolderMoved &&
                        it.selection == HomeSelection.None &&
                        it.files.folders.none { f -> f.path == source.path }
                }
            }

            vm.openFolder(dest.path)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.path == dest.path &&
                        it.files.folders.any { f -> f.path == FolderPath("Dest/Source") }
                }
            }

            vm.navigateUp()
            vm.undo(moved.message!!.undo as HomeUndo.MoveFolder)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.folders.any { f -> f.path == source.path }
                }
            }
        }
    }

    @Test
    fun moveFolderRejectsSelfAndDescendantTargets() = runBlocking {
        val parent = noteStore.createFolder(FolderPath.Root, "Parent")
        val child = noteStore.createFolder(parent.path, "Child")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { it.files.folders.any { f -> f.path == parent.path } } }

            selectFolder(vm, parent)
            vm.moveSelectionTo(parent.path)
            withTimeout(5_000) { vm.uiState.first { it.message?.notice == HomeNotice.InvalidMoveTarget } }
            vm.onMessageShown()

            vm.moveSelectionTo(child.path)
            withTimeout(5_000) { vm.uiState.first { it.message?.notice == HomeNotice.InvalidMoveTarget } }
        }
    }

    @Test
    fun stalledRelocationIsExposedAndCanBeAbandoned() = runBlocking {
        val journalId = "op-00000000-0000-0000-0000-000000000001"
        val journalDir = File(vaultDir, ".looma/operations/$journalId").apply { mkdirs() }
        File(journalDir, "intent.properties").writeText("corrupt")

        withViewModel { vm ->
            vm.refresh()
            val stalledState = withTimeout(5_000) {
                vm.uiState.first { it.stalledRelocation?.journalId == journalId }
            }
            assertEquals(journalId, stalledState.stalledRelocation?.journalId)
            assertEquals(journalId, noteStore.stalledRelocation.value?.journalId)

            vm.abandonStalledRelocation()
            withTimeout(5_000) {
                vm.uiState.first {
                    it.stalledRelocation == null &&
                        it.message?.notice == HomeNotice.StalledRelocationAbandoned
                }
            }
            assertNull(noteStore.stalledRelocation.value)
            assertFalse(journalDir.exists())
            assertTrue(File(vaultDir, ".looma/abandoned-operations/$journalId").isDirectory)
        }
    }

    @Test
    fun deleteEmptyFolderRemovesDirectoryWithoutUndo() = runBlocking {
        val folder = noteStore.createFolder(FolderPath.Root, "Empty")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { it.files.folders.any { f -> f.path == folder.path } } }

            selectFolder(vm, folder)
            vm.startFolderDelete()
            val confirm = withTimeout(5_000) {
                vm.uiState.first { it.dialog is HomeFileDialog.DeleteFolder }.dialog as HomeFileDialog.DeleteFolder
            }
            assertTrue(confirm.paths.isEmpty())

            vm.confirmDeleteFolder()
            val deleted = withTimeout(5_000) {
                vm.uiState.first {
                    it.dialog == null &&
                        it.message?.notice == HomeNotice.FolderDeleted(0) &&
                        it.files.folders.none { f -> f.path == folder.path }
                }
            }
            assertNull(deleted.message?.undo)
            assertFalse(File(vaultDir, "Empty").exists())
        }
    }

    @Test
    fun multiNoteSelectionSupportsClearSelectionBatchMoveDeleteAndUndo() = runBlocking {
        val first = noteStore.create("First", FolderPath.Root, "# First")
        val second = noteStore.create("Second", FolderPath.Root, "# Second")
        val dest = noteStore.createFolder(FolderPath.Root, "BatchDest")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.notes.any { n -> n.id == first.id } &&
                        it.files.notes.any { n -> n.id == second.id } &&
                        it.files.folders.any { f -> f.path == dest.path }
                }
            }

            selectNote(vm, first.id)
            assertNull(vm.onNoteClick(second.id))
            val selecting = withTimeout(5_000) {
                vm.uiState.first {
                    it.topBarMode == HomeTopBarMode.Selection &&
                        it.selectedNotes.map { n -> n.id }.toSet() == setOf(first.id, second.id)
                }
            }
            assertEquals(2, selecting.selectedNotes.size)

            vm.clearSelection()
            withTimeout(5_000) {
                vm.uiState.first {
                    it.selection == HomeSelection.None && it.topBarMode == HomeTopBarMode.Root
                }
            }

            selectNote(vm, first.id)
            assertNull(vm.onNoteClick(second.id))
            withTimeout(5_000) {
                vm.uiState.first {
                    it.selectedNotes.map { n -> n.id }.toSet() == setOf(first.id, second.id)
                }
            }
            vm.moveSelectionTo(dest.path)
            val moved = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Moved(2) &&
                        it.files.notes.none { n -> n.id == first.id || n.id == second.id }
                }
            }
            vm.undo(moved.message!!.undo as HomeUndo.MoveNotes)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.notes.count { n -> n.id == first.id || n.id == second.id } == 2
                }
            }

            selectNote(vm, first.id)
            assertNull(vm.onNoteClick(second.id))
            withTimeout(5_000) {
                vm.uiState.first {
                    it.selectedNotes.map { n -> n.id }.toSet() == setOf(first.id, second.id)
                }
            }
            vm.deleteSelected()
            val deleted = withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Deleted(2) &&
                        it.files.notes.none { n -> n.id == first.id || n.id == second.id }
                }
            }
            vm.undo(deleted.message!!.undo as HomeUndo.RestoreNotes)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.message?.notice == HomeNotice.Undone &&
                        it.files.notes.count { n -> n.id == first.id || n.id == second.id } == 2
                }
            }
        }
    }

    @Test
    fun dialogsValidateInvalidNameAndNameTakenForNotesAndFolders() = runBlocking {
        val alpha = noteStore.create("Alpha", FolderPath.Root, "# Alpha")
        noteStore.create("Beta", FolderPath.Root, "# Beta")
        noteStore.createFolder(FolderPath.Root, "Existing")
        val target = noteStore.createFolder(FolderPath.Root, "Target")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.notes.any { n -> n.id == alpha.id } &&
                        it.files.folders.any { f -> f.path == target.path }
                }
            }

            selectNote(vm, alpha.id)
            vm.startRename()
            val renameDialog = withTimeout(5_000) {
                vm.uiState.first { it.dialog is HomeFileDialog.Rename }.dialog as HomeFileDialog.Rename
            }
            vm.confirmRename(renameDialog, "bad/name")
            withTimeout(5_000) {
                vm.uiState.first { (it.dialog as? HomeFileDialog.Rename)?.error == HomeFileError.INVALID_NAME }
            }
            vm.confirmRename(renameDialog, "Beta")
            withTimeout(5_000) {
                vm.uiState.first { (it.dialog as? HomeFileDialog.Rename)?.error == HomeFileError.NAME_TAKEN }
            }
            vm.dismissDialog()
            withTimeout(5_000) { vm.uiState.first { it.dialog == null } }

            vm.startNewFolder()
            withTimeout(5_000) { vm.uiState.first { it.dialog is HomeFileDialog.NewFolder } }
            vm.confirmNewFolder("bad:name")
            withTimeout(5_000) {
                vm.uiState.first { (it.dialog as? HomeFileDialog.NewFolder)?.error == HomeFileError.INVALID_NAME }
            }
            vm.confirmNewFolder("Existing")
            withTimeout(5_000) {
                vm.uiState.first { (it.dialog as? HomeFileDialog.NewFolder)?.error == HomeFileError.NAME_TAKEN }
            }
            vm.dismissDialog()
            withTimeout(5_000) { vm.uiState.first { it.dialog == null } }

            selectFolder(vm, target)
            vm.startFolderRename()
            withTimeout(5_000) { vm.uiState.first { it.dialog is HomeFileDialog.RenameFolder } }
            vm.confirmRenameFolder("bad/name")
            withTimeout(5_000) {
                vm.uiState.first { (it.dialog as? HomeFileDialog.RenameFolder)?.error == HomeFileError.INVALID_NAME }
            }
            vm.confirmRenameFolder("Existing")
            withTimeout(5_000) {
                vm.uiState.first { (it.dialog as? HomeFileDialog.RenameFolder)?.error == HomeFileError.NAME_TAKEN }
            }
            vm.dismissDialog()
            withTimeout(5_000) { vm.uiState.first { it.dialog == null } }
        }
    }

    @Test
    fun createNoteInSubfolderAndFailurePath() = runBlocking {
        val work = noteStore.createFolder(FolderPath.Root, "Work")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { it.files.folders.any { f -> f.path == work.path } } }

            vm.openFolder(work.path)
            withTimeout(5_000) { vm.uiState.first { it.files.path == work.path } }

            val createdId = vm.createNote("Sub Note")
            assertNotNull(createdId)
            assertEquals(NotePath("Work/Sub Note.md"), createdId!!.path)
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.notes.any { n -> n.id == createdId } &&
                        it.recentReveal?.noteId == createdId
                }
            }

            Shadows.shadowOf(app).denyPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
            vaults.refresh()

            val failedId = vm.createNote("Blocked")
            assertNull(failedId)
            withTimeout(5_000) { vm.uiState.first { it.message?.notice == HomeNotice.CreateFailed } }
        }
    }

    @Test
    fun setSortTitleDescendingOrdersNotesReverseAlphabetically() = runBlocking {
        noteStore.create("Alpha", FolderPath.Root, "# Alpha")
        noteStore.create("Gamma", FolderPath.Root, "# Gamma")
        noteStore.create("Beta", FolderPath.Root, "# Beta")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) { vm.uiState.first { it.files.notes.size == 3 } }

            vm.setSort(NoteSort.TITLE_DESCENDING)
            val sorted = withTimeout(5_000) {
                vm.uiState.first { it.sort == NoteSort.TITLE_DESCENDING }
            }
            assertEquals(listOf("Gamma", "Beta", "Alpha"), sorted.files.notes.map { it.title })
        }
    }

    @Test
    fun refreshLoadsCachedNotesFirstAndReportsUnreadableCount() = runBlocking {
        noteStore.create("Cached", FolderPath.Root, "# Cached")
        noteIndex.refresh()

        val freshFiles = NoteFiles()
        val freshIndex = NoteIndex(IndexStore(db, freshFiles), freshFiles, vaults, noteStore, scope)
        File(vaultDir, "oversized.md").writeBytes(ByteArray(2 * 1024 * 1024 + 1) { 'a'.code.toByte() })

        val vm = HomeViewModel(noteStore, freshIndex)
        val collector = scope.launch { vm.uiState.collect {} }
        try {
            vm.refresh()
            assertTrue(withTimeout(5_000) { vm.isReady.first { it } })
            val loaded = withTimeout(5_000) {
                vm.uiState.first {
                    !it.isLoading &&
                        it.unreadableCount == 1 &&
                        it.files.notes.any { n -> n.title == "Cached" }
                }
            }
            assertEquals(1, loaded.unreadableCount)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun selectionKeepAliveDropsExternallyRemovedNotes() = runBlocking {
        val keep = noteStore.create("Keep", FolderPath.Root, "# Keep")
        val drop = noteStore.create("Drop", FolderPath.Root, "# Drop")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.notes.any { n -> n.id == keep.id } &&
                        it.files.notes.any { n -> n.id == drop.id }
                }
            }

            selectNote(vm, keep.id)
            assertNull(vm.onNoteClick(drop.id))
            withTimeout(5_000) {
                vm.uiState.first {
                    it.selectedNotes.map { n -> n.id }.toSet() == setOf(keep.id, drop.id)
                }
            }

            val vault = vaults.requireCurrentVault()
            File(vaultDir, drop.id.path.relativePath).delete()
            noteStore.applyExternalChanges(vault, changed = emptyList(), removed = listOf(drop.id.path))
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.notes.none { n -> n.id == drop.id } &&
                        it.selection == HomeSelection.Notes(setOf(keep.id)) &&
                        it.selectedNotes.map { n -> n.id } == listOf(keep.id)
                }
            }

            File(vaultDir, keep.id.path.relativePath).delete()
            noteStore.applyExternalChanges(vault, changed = emptyList(), removed = listOf(keep.id.path))
            withTimeout(5_000) {
                vm.uiState.first {
                    it.selection == HomeSelection.None && it.topBarMode == HomeTopBarMode.Root
                }
            }
        }
    }

    @Test
    fun deleteSelectedEmitsSingleIndexUpdateForMultipleNotesAndHandlesPartialFailure() = runBlocking {
        val one = noteStore.create("One", FolderPath.Root, "# One")
        val two = noteStore.create("Two", FolderPath.Root, "# Two")
        val three = noteStore.create("Three", FolderPath.Root, "# Three")

        withViewModel { vm ->
            vm.refresh()
            withTimeout(5_000) {
                vm.uiState.first {
                    it.files.notes.map { n -> n.id }.toSet() == setOf(one.id, two.id, three.id)
                }
            }

            selectNote(vm, one.id)
            assertNull(vm.onNoteClick(two.id))
            assertNull(vm.onNoteClick(three.id))
            withTimeout(5_000) {
                vm.uiState.first {
                    it.selectedNotes.map { n -> n.id }.toSet() == setOf(one.id, two.id, three.id)
                }
            }

            val updates = mutableListOf<IndexChange.Updated>()
            val changeCollector = scope.launch {
                indexStore.changes.collect { change ->
                    if (change is IndexChange.Updated) updates += change
                }
            }
            try {
                vm.deleteSelected()
                val deleted = withTimeout(5_000) {
                    vm.uiState.first {
                        it.message?.notice == HomeNotice.Deleted(3) &&
                            it.files.notes.isEmpty()
                    }
                }
                assertEquals(1, updates.size)
                assertEquals(
                    setOf(one.id.path, two.id.path, three.id.path),
                    updates.single().removed.toSet(),
                )
                val undo = deleted.message?.undo as HomeUndo.RestoreNotes
                assertEquals(3, undo.trashIds.size)

                vm.undo(undo)
                withTimeout(5_000) {
                    vm.uiState.first {
                        it.message?.notice == HomeNotice.Undone &&
                            it.files.notes.size == 3
                    }
                }

                assertTrue(File(vaultDir, two.id.path.relativePath).delete())
                selectNote(vm, one.id)
                assertNull(vm.onNoteClick(two.id))
                withTimeout(5_000) {
                    vm.uiState.first {
                        it.selectedNotes.map { n -> n.id }.toSet() == setOf(one.id, two.id)
                    }
                }

                updates.clear()
                vm.deleteSelected()
                val partial = withTimeout(5_000) {
                    vm.uiState.first {
                        it.message?.notice == HomeNotice.DeletePartial(1, 1) &&
                            it.files.notes.none { n -> n.id == one.id }
                    }
                }
                assertEquals(1, updates.size)
                assertEquals(listOf(one.id.path), updates.single().removed)
                val partialUndo = partial.message?.undo as HomeUndo.RestoreNotes
                assertEquals(1, partialUndo.trashIds.size)
            } finally {
                changeCollector.cancel()
            }
        }
    }
}

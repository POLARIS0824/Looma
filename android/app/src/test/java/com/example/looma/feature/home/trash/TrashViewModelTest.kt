package com.example.looma.feature.home.trash

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.FolderPath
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
class TrashViewModelTest {
    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var vaults: VaultRepository
    private lateinit var noteStore: NoteStore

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
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-trash-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        val storage = VaultStorageAccess(context)
        vaults = VaultRepository(context, storage, scope)
        runBlocking {
            assertNull(vaults.connect(vaultDir))
        }
        noteStore = NoteStore(vaults, IndexStore(db, NoteFiles()))
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        vaultDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun loadReportsEmptyAndLoadFailedStates() = runBlocking {
        val vm = TrashViewModel(noteStore)
        vm.load()
        val empty = withTimeout(5_000) { vm.uiState.first { !it.isLoading } }
        assertTrue(empty.isEmpty)
        assertFalse(empty.canBulk)
        assertFalse(empty.loadFailed)

        Shadows.shadowOf(app).denyPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        vaults.refresh()
        vm.load()
        val failed = withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.loadFailed } }
        assertTrue(failed.loadFailed)
        assertFalse(failed.isEmpty)
        assertFalse(failed.canBulk)
    }

    @Test
    fun restoreAndUndoCycleThroughMessageStateWithoutCallbacks() = runBlocking {
        val note = noteStore.create("Draft", FolderPath.Root, "# Draft")
        val trashed = noteStore.trash(note.id)

        val vm = TrashViewModel(noteStore)
        vm.load()
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 1 } }
        assertEquals("Draft", loaded.items.single().title)
        assertEquals("Draft.md", loaded.items.single().originalPath)
        assertTrue(loaded.canBulk)

        vm.restore(trashed.trashId)
        val restored = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.Restored && it.items.isEmpty() }
        }
        assertEquals("# Draft", noteStore.read(note.id).content)
        val undoId = restored.message?.undo
        assertNotNull(undoId)
        val firstGen = restored.message!!.generation

        vm.undo(undoId!!)
        val undone = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.Undone && it.items.size == 1 }
        }
        assertTrue(undone.message!!.generation > firstGen)

        vm.onMessageShown()
        assertNull(vm.uiState.value.message)
    }

    @Test
    fun restoreMissingTrashIdReportsRestoreFailedWithoutUndo() = runBlocking {
        val vm = TrashViewModel(noteStore)
        vm.load()
        withTimeout(5_000) { vm.uiState.first { !it.isLoading } }

        vm.restore("missing-id")
        val failed = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.RestoreFailed }
        }
        assertNull(failed.message?.undo)
    }

    @Test
    fun deleteConfirmLivesInStateAndSupportsDismissAndConfirm() = runBlocking {
        val n1 = noteStore.create("One", FolderPath.Root, "1")
        val n2 = noteStore.create("Two", FolderPath.Root, "2")
        noteStore.trash(n1.id)
        noteStore.trash(n2.id)

        val vm = TrashViewModel(noteStore)
        vm.load()
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 2 } }
        val target = loaded.items.first()

        vm.askDelete(target)
        assertEquals(TrashConfirm.DeleteOne(target), vm.uiState.value.confirm)

        vm.dismissConfirm()
        assertNull(vm.uiState.value.confirm)

        vm.askDelete(target)
        vm.confirmDelete()
        val afterDelete = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.Deleted && it.items.size == 1 }
        }
        assertNull(afterDelete.confirm)
        assertTrue(afterDelete.items.none { it.trashId == target.trashId })
    }

    @Test
    fun restoreAllAndEmptyTrashUpdateStateAndEmitBulkOutcome() = runBlocking {
        val a = noteStore.create("A", FolderPath.Root, "a")
        val b = noteStore.create("B", FolderPath.Root, "b")
        noteStore.trash(a.id)
        noteStore.trash(b.id)

        val vm = TrashViewModel(noteStore)
        vm.load()
        withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 2 } }

        vm.restoreAll()
        val restoredAll = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice is TrashNotice.RestoredAll && it.items.isEmpty() }
        }
        val restoreNotice = restoredAll.message!!.notice as TrashNotice.RestoredAll
        assertEquals(2, restoreNotice.outcome.succeeded)
        assertEquals(0, restoreNotice.outcome.failed)
        assertEquals("a", noteStore.read(a.id).content)
        assertEquals("b", noteStore.read(b.id).content)

        noteStore.trash(a.id)
        noteStore.trash(b.id)
        vm.load()
        withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 2 } }

        vm.askEmpty()
        assertEquals(TrashConfirm.EmptyTrash, vm.uiState.value.confirm)
        vm.confirmEmpty()
        val emptied = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice is TrashNotice.Emptied && it.items.isEmpty() }
        }
        assertNull(emptied.confirm)
        val emptyNotice = emptied.message!!.notice as TrashNotice.Emptied
        assertEquals(2, emptyNotice.outcome.succeeded)
        assertEquals(0, emptyNotice.outcome.failed)
    }

    @Test
    fun restoreConflictReportsRestoreFailedAndPartialRestoreAllReportsMixedOutcome() = runBlocking {
        val okNote = noteStore.create("Keep", FolderPath.Root, "keep body")
        val conflictNote = noteStore.create("Collide", FolderPath.Root, "trashed body")
        noteStore.trash(okNote.id)
        val trashedConflict = noteStore.trash(conflictNote.id)
        val occupant = noteStore.create("Collide", FolderPath.Root, "occupant body")

        val vm = TrashViewModel(noteStore)
        vm.load()
        withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 2 } }

        vm.restore(trashedConflict.trashId)
        val singleFailed = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.RestoreFailed }
        }
        assertNull(singleFailed.message?.undo)
        assertEquals(2, singleFailed.items.size)
        assertEquals("occupant body", noteStore.read(occupant.id).content)

        vm.restoreAll()
        val partial = withTimeout(5_000) {
            vm.uiState.first {
                it.busy == TrashBusy.None && it.message?.notice is TrashNotice.RestoredAll && it.items.size == 1
            }
        }
        val outcome = (partial.message!!.notice as TrashNotice.RestoredAll).outcome
        assertEquals(1, outcome.succeeded)
        assertEquals(1, outcome.failed)
        assertEquals(trashedConflict.trashId, partial.items.single().trashId)
        assertFalse(partial.isEmpty)
        assertTrue(partial.canBulk)
        assertEquals("keep body", noteStore.read(okNote.id).content)
        assertEquals("occupant body", noteStore.read(occupant.id).content)
    }

    @Test
    fun confirmDeleteAndConfirmEmptyResetBusyAndClearConfirmWhenVaultUnavailable() = runBlocking {
        val n1 = noteStore.create("One", FolderPath.Root, "1")
        val n2 = noteStore.create("Two", FolderPath.Root, "2")
        noteStore.trash(n1.id)
        noteStore.trash(n2.id)

        val vm = TrashViewModel(noteStore)
        vm.load()
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 2 } }
        val target = loaded.items.first()

        Shadows.shadowOf(app).denyPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        vaults.refresh()

        vm.askDelete(target)
        assertEquals(TrashConfirm.DeleteOne(target), vm.uiState.value.confirm)
        vm.confirmDelete()
        val afterDeleteFail = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.confirm == null }
        }
        assertEquals(TrashBusy.None, afterDeleteFail.busy)
        assertNull(afterDeleteFail.confirm)
        assertEquals(2, afterDeleteFail.items.size)

        vm.askEmpty()
        assertEquals(TrashConfirm.EmptyTrash, vm.uiState.value.confirm)
        vm.confirmEmpty()
        val afterEmptyFail = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.confirm == null }
        }
        assertEquals(TrashBusy.None, afterEmptyFail.busy)
        assertNull(afterEmptyFail.confirm)
        assertEquals(2, afterEmptyFail.items.size)
    }

    @Test
    fun deletingLastTrashItemUpdatesIsEmptyAndCanBulk() = runBlocking {
        val note = noteStore.create("Last", FolderPath.Root, "last")
        noteStore.trash(note.id)

        val vm = TrashViewModel(noteStore)
        vm.load()
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 1 } }
        assertFalse(loaded.isEmpty)
        assertTrue(loaded.canBulk)

        val target = loaded.items.single()
        vm.askDelete(target)
        vm.confirmDelete()
        val afterDelete = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.Deleted && it.items.isEmpty() }
        }
        assertNull(afterDelete.confirm)
        assertTrue(afterDelete.isEmpty)
        assertFalse(afterDelete.canBulk)
    }

    @Test
    fun singleItemActionsUpdateStateIncrementallyWithoutRescanningWhileFailuresAndBulkRefresh() = runBlocking {
        val n1 = noteStore.create("First", FolderPath.Root, "1")
        val n2 = noteStore.create("Second", FolderPath.Root, "2")
        val n3 = noteStore.create("Third", FolderPath.Root, "3")
        val t1 = noteStore.trash(n1.id)
        val t2 = noteStore.trash(n2.id)
        val t3 = noteStore.trash(n3.id)

        val vm = TrashViewModel(noteStore)
        vm.load()
        withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 3 } }

        val externalNote = noteStore.create("External", FolderPath.Root, "ext")
        val externalTrash = noteStore.trash(externalNote.id)

        vm.restore(t1.trashId)
        val afterRestore = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.Restored }
        }
        assertEquals(2, afterRestore.items.size)
        assertTrue(afterRestore.items.none { it.trashId == t1.trashId })
        assertTrue(afterRestore.items.none { it.trashId == externalTrash.trashId })

        val undoId = afterRestore.message!!.undo!!
        vm.undo(undoId)
        val afterUndo = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.Undone }
        }
        assertEquals(3, afterUndo.items.size)
        assertTrue(afterUndo.items.any { it.originalPath == n1.id.path.relativePath })
        assertTrue(afterUndo.items.none { it.trashId == externalTrash.trashId })

        val deleteTarget = afterUndo.items.first { it.trashId == t2.trashId }
        vm.askDelete(deleteTarget)
        vm.confirmDelete()
        val afterDelete = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.Deleted }
        }
        assertEquals(2, afterDelete.items.size)
        assertTrue(afterDelete.items.none { it.trashId == t2.trashId })
        assertTrue(afterDelete.items.none { it.trashId == externalTrash.trashId })

        vm.restore("missing-id")
        val afterFailedRestore = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice == TrashNotice.RestoreFailed }
        }
        assertEquals(3, afterFailedRestore.items.size)
        assertTrue(afterFailedRestore.items.any { it.trashId == externalTrash.trashId })

        val externalNote2 = noteStore.create("ExternalTwo", FolderPath.Root, "ext2")
        val externalTrash2 = noteStore.trash(externalNote2.id)

        vm.restoreAll()
        val afterRestoreAll = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice is TrashNotice.RestoredAll }
        }
        assertEquals(listOf(externalTrash2.trashId), afterRestoreAll.items.map { it.trashId })

        val externalNote3 = noteStore.create("ExternalThree", FolderPath.Root, "ext3")
        val externalTrash3 = noteStore.trash(externalNote3.id)

        vm.askEmpty()
        vm.confirmEmpty()
        val afterEmpty = withTimeout(5_000) {
            vm.uiState.first { it.busy == TrashBusy.None && it.message?.notice is TrashNotice.Emptied }
        }
        assertEquals(listOf(externalTrash3.trashId), afterEmpty.items.map { it.trashId })
        assertTrue(t3.trashId != externalTrash3.trashId)
    }
}

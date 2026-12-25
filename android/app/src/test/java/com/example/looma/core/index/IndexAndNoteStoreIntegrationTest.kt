package com.example.looma.core.index

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.ChangedNote
import com.example.looma.core.note.ExternalTrashResult
import com.example.looma.core.note.LinkHint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteIndexPort
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.NoteWriteMode
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class IndexAndNoteStoreIntegrationTest {
    private lateinit var context: Context
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        context = app
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        db = Room.inMemoryDatabaseBuilder(context, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-test-${UUID.randomUUID()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        vaultDir.deleteRecursively()
    }

    @Test
    fun incrementalScanAndVersionGuardWork() = runBlocking {
        val files = NoteFiles()
        val store = IndexStore(db, files)
        val scanner = VaultScanner(store, files)
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)

        File(vaultDir, "a.md").writeText("# Alpha\n[[b]]")
        File(vaultDir, "b.md").writeText("# Beta")

        val first = scanner.scan(vault)
        assertEquals(2, first.notes.size)
        assertEquals(1L, first.version)
        assertTrue(first.complete)

        val second = scanner.scan(vault)
        assertEquals(1L, second.version)
        assertEquals(2, second.notes.size)

        val wiki = store.wikiContext(NoteId(vault.id, NotePath("b.md")))
        assertEquals(listOf(NoteId(vault.id, NotePath("a.md"))), wiki.backlinks.map { it.id })

        val staleApplied = store.applyIfVersion(
            vault = vault,
            delta = IndexDelta(vault.id, removed = listOf(NotePath("b.md"))),
            expectedVersion = 0L,
        )
        assertEquals(false, staleApplied)
        assertEquals(2, store.load(vault.id).size)
    }

    @Test
    fun noteStoreWritesPropagateToIndexAndNoteIndexListing() = runBlocking {
        val storage = VaultStorageAccess(context)
        val vaults = VaultRepository(context, storage, scope)
        assertNull(vaults.connect(vaultDir))

        val files = NoteFiles()
        val indexStore = IndexStore(db, files)
        val noteStore = NoteStore(vaults, indexStore)
        val noteIndex = NoteIndex(indexStore, files, vaults, noteStore, scope)

        val initial = noteIndex.refresh()
        assertEquals(0, initial.items.size)

        val created = noteStore.create("First", FolderPath.Root, "# First\nBody")
        assertEquals(1, noteIndex.listing.value?.items?.size)
        assertEquals("First", noteIndex.listing.value?.items?.single()?.title)

        val saved = noteStore.save(created.id, "# Updated Title\nNew body", NoteWriteMode.Checked(created.revision))
        assertEquals("Updated Title", noteIndex.listing.value?.items?.single()?.title)

        val renamed = noteStore.renameNote(saved.id, "Renamed")
        assertEquals(NotePath("Renamed.md"), renamed.note.id.path)
        assertEquals(listOf(NotePath("Renamed.md")), noteIndex.listing.value?.items?.map { it.id.path })

        val trashed = noteStore.trash(renamed.note.id)
        assertEquals(0, noteIndex.listing.value?.items?.size)

        val restored = noteStore.restoreTrashed(listOf(trashed.trashId), renamed.note.id.vaultId)
        assertEquals(1, restored.restored.size)
        assertEquals(1, noteIndex.listing.value?.items?.size)
    }

    @Test
    fun loadCachedReadsRoomAndDoesNotLoseNewerState() = runBlocking {
        val storage = VaultStorageAccess(context)
        val vaults = VaultRepository(context, storage, scope)
        assertNull(vaults.connect(vaultDir))
        val vault = vaults.requireCurrentVault()

        val files = NoteFiles()
        val indexStore = IndexStore(db, files)
        File(vaultDir, "cached.md").writeText("# Cached")
        indexStore.apply(NoteChange(vault, changed = listOf(ChangedNote(NotePath("cached.md")))))

        val noteStore = NoteStore(vaults, indexStore)
        val noteIndex = NoteIndex(indexStore, files, vaults, noteStore, scope)

        val cached = noteIndex.loadCached()
        assertNotNull(cached)
        assertEquals(listOf("Cached"), cached?.items?.map { it.title })
        assertEquals(false, cached?.complete)
    }

    @Test
    fun trashIfRespectsNotifyIndexParameter() = runBlocking {
        val storage = VaultStorageAccess(context)
        val vaults = VaultRepository(context, storage, scope)
        assertNull(vaults.connect(vaultDir))
        val vault = vaults.requireCurrentVault()

        val appliedChanges = mutableListOf<NoteChange>()
        val recordingIndex = object : NoteIndexPort {
            override suspend fun apply(change: NoteChange) {
                appliedChanges += change
            }

            override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
        }
        val noteStore = NoteStore(vaults, recordingIndex)

        File(vaultDir, "immediate.md").writeText("# Immediate")
        File(vaultDir, "deferred-1.md").writeText("# Deferred 1")
        File(vaultDir, "deferred-2.md").writeText("# Deferred 2")

        assertEquals(
            ExternalTrashResult.Trashed,
            noteStore.trashIf(vault, NotePath("immediate.md")) { true },
        )
        assertEquals(1, appliedChanges.size)
        assertEquals(listOf(NotePath("immediate.md")), appliedChanges.single().removed)

        appliedChanges.clear()
        assertEquals(
            ExternalTrashResult.Trashed,
            noteStore.trashIf(vault, NotePath("deferred-1.md"), notifyIndex = false) { true },
        )
        assertEquals(
            ExternalTrashResult.Trashed,
            noteStore.trashIf(vault, NotePath("deferred-2.md"), notifyIndex = false) { true },
        )
        assertTrue(appliedChanges.isEmpty())

        noteStore.applyExternalChanges(
            vault = vault,
            changed = emptyList(),
            removed = listOf(NotePath("deferred-1.md"), NotePath("deferred-2.md")),
            attachmentsChanged = false,
        )
        assertEquals(1, appliedChanges.size)
        assertEquals(
            listOf(NotePath("deferred-1.md"), NotePath("deferred-2.md")),
            appliedChanges.single().removed,
        )
    }
}

package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.vault.VaultProvider
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NoteStoreBatchTrashTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class CountingVaultProvider(private val vault: Vault) : VaultProvider {
        val requireCalls = AtomicInteger(0)

        override suspend fun requireCurrentVault(): Vault {
            requireCalls.incrementAndGet()
            return vault
        }
    }

    private class RecordingIndexPort : NoteIndexPort {
        val applyCalls = CopyOnWriteArrayList<NoteChange>()

        override suspend fun apply(change: NoteChange) {
            applyCalls += change
        }

        override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
    }

    private fun newFixture(): Triple<File, Vault, Pair<CountingVaultProvider, RecordingIndexPort>> {
        val root = tempFolder.newFolder()
        val vault = Vault(VaultId("vault-${root.name}"), root.absolutePath)
        return Triple(root, vault, CountingVaultProvider(vault) to RecordingIndexPort())
    }

    @Test
    fun trashNotesBatchesVaultLookupAndIndexApplyIntoSingleCommit() = runTest {
        val (root, vault, fakes) = newFixture()
        val (vaultProvider, indexPort) = fakes
        val fileStore = NoteFileStore(vault)
        val created = (1..5).map { i -> fileStore.create("Note $i", FolderPath.Root, "# Note $i") }
        val ids = created.map { it.id }
        val store = NoteStore(vaultProvider, indexPort)

        val outcome = store.trashNotes(ids, vault.id)

        assertEquals(5, outcome.trashed.size)
        assertEquals(0, outcome.failed)
        assertEquals(ids.map { it.path }, outcome.trashed.map { it.originalPath })
        assertEquals(1, vaultProvider.requireCalls.get())
        assertEquals(1, indexPort.applyCalls.size)
        val applied = indexPort.applyCalls.single()
        assertEquals(vault, applied.vault)
        assertTrue(applied.changed.isEmpty())
        assertEquals(ids.map { it.path }, applied.removed)
        for (id in ids) {
            assertFalse(File(root, id.path.relativePath).exists())
        }
        assertEquals(5, fileStore.trashed().size)
    }

    @Test
    fun trashNotesToleratesPartialIoFailuresAndCommitsOnlyTrashedNotes() = runTest {
        val (root, vault, fakes) = newFixture()
        val (vaultProvider, indexPort) = fakes
        val fileStore = NoteFileStore(vault)
        val n1 = fileStore.create("Valid1", FolderPath.Root, "one")
        val n2 = fileStore.create("Valid2", FolderPath("sub"), "two")
        val n3 = fileStore.create("Valid3", FolderPath.Root, "three")
        val missing = NoteId(vault.id, NotePath("missing.md"))
        val wrongVault = NoteId(VaultId("other-vault"), NotePath("other.md"))
        val invalidPath = NoteId(vault.id, NotePath("../escape.md"))
        val store = NoteStore(vaultProvider, indexPort)

        val outcome = store.trashNotes(
            listOf(n1.id, missing, wrongVault, invalidPath, n2.id, n3.id),
            vault.id,
        )

        val expectedPaths = listOf(n1.id.path, n2.id.path, n3.id.path)
        assertEquals(expectedPaths, outcome.trashed.map { it.originalPath })
        assertEquals(3, outcome.failed)
        assertEquals(1, vaultProvider.requireCalls.get())
        assertEquals(1, indexPort.applyCalls.size)
        assertEquals(expectedPaths, indexPort.applyCalls.single().removed)
        for (path in expectedPaths) {
            assertFalse(File(root, path.relativePath).exists())
        }
        assertEquals(3, fileStore.trashed().size)
    }

    @Test
    fun trashNotesSkipsIndexApplyWhenAllNotesFail() = runTest {
        val (_, vault, fakes) = newFixture()
        val (vaultProvider, indexPort) = fakes
        val store = NoteStore(vaultProvider, indexPort)

        val outcome = store.trashNotes(
            listOf(
                NoteId(vault.id, NotePath("missing1.md")),
                NoteId(vault.id, NotePath("missing2.md")),
            ),
            vault.id,
        )

        assertTrue(outcome.trashed.isEmpty())
        assertEquals(2, outcome.failed)
        assertEquals(1, vaultProvider.requireCalls.get())
        assertTrue(indexPort.applyCalls.isEmpty())
    }

    @Test
    fun trashNotesEmptyInputSkipsWriteLockAndIndexApply() = runTest {
        val (_, vault, fakes) = newFixture()
        val (vaultProvider, indexPort) = fakes
        val store = NoteStore(vaultProvider, indexPort)

        val outcome = store.trashNotes(emptyList(), vault.id)

        assertEquals(TrashNotesOutcome(emptyList(), 0), outcome)
        assertEquals(0, vaultProvider.requireCalls.get())
        assertTrue(indexPort.applyCalls.isEmpty())
    }

    @Test
    fun fileStoreTrashNotesChecksCancellationBetweenItems() = runTest {
        val (root, vault, _) = newFixture()
        val fileStore = NoteFileStore(vault)
        val created = (1..4).map { i -> fileStore.create("Cancel $i", FolderPath.Root, "body $i") }
        val ids = created.map { it.id }

        val recorded = mutableListOf<TrashedNote>()
        try {
            fileStore.trashNotes(
                ids = ids,
                onTrashed = { recorded += it },
                ensureActive = {
                    if (recorded.size >= 2) throw CancellationException("cancelled mid-batch")
                },
            )
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
        }

        assertEquals(2, recorded.size)
        assertFalse(File(root, ids[0].path.relativePath).exists())
        assertFalse(File(root, ids[1].path.relativePath).exists())
        assertTrue(File(root, ids[2].path.relativePath).exists())
        assertTrue(File(root, ids[3].path.relativePath).exists())

        val cancelledJob = Job().apply { cancel() }
        try {
            kotlinx.coroutines.withContext(cancelledJob) {
                fileStore.trashNotes(ids.drop(2))
            }
            fail("Expected CancellationException for pre-cancelled context")
        } catch (_: CancellationException) {
        }
        assertTrue(File(root, ids[2].path.relativePath).exists())
        assertTrue(File(root, ids[3].path.relativePath).exists())
    }

    @Test
    fun trashNotesMidFlightCancellationFlushesAlreadyTrashedNotesToIndex() = runBlocking {
        val (root, vault, fakes) = newFixture()
        val (vaultProvider, indexPort) = fakes
        val fileStore = NoteFileStore(vault)
        val ids = (1..200).map { i ->
            val file = File(root, "batch-$i.md").apply { writeText("# Batch $i") }
            NoteId(vault.id, NotePath(file.name))
        }
        val store = NoteStore(vaultProvider, indexPort)
        val trashDir = File(root, ".looma/trash")

        val job = launch(Dispatchers.Default) {
            store.trashNotes(ids, vault.id)
        }

        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            val hasTrashedFile = trashDir.listFiles()?.any { it.extension == "md" } == true
            if (hasTrashedFile || !job.isActive) break
            Thread.yield()
        }
        job.cancelAndJoin()

        val trashedOnDisk = fileStore.trashed()
        assertTrue(trashedOnDisk.isNotEmpty())
        assertEquals(1, indexPort.applyCalls.size)
        val flushedPaths = indexPort.applyCalls.single().removed.toSet()
        assertEquals(trashedOnDisk.map { it.originalPath }.toSet(), flushedPaths)
        for (id in ids) {
            val existsOnDisk = File(root, id.path.relativePath).exists()
            assertEquals(id.path !in flushedPaths, existsOnDisk)
        }
    }
}

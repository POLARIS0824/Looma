package com.example.looma.core.index

import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.ChangedNote
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.WrittenContent
import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.search.data.SearchDatabase
import com.example.looma.feature.search.data.SearchHistoryEntity
import com.example.looma.feature.sync.data.SyncDatabase
import com.example.looma.feature.sync.data.SyncEntryEntity
import com.example.looma.feature.sync.data.SyncVaultStateEntity
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class IndexStoreDesktopTest {
    private lateinit var tempDir: File
    private lateinit var appPaths: AppPaths
    private lateinit var vaultDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("looma-room-kmp-test").toFile()
        appPaths = AppPaths(File(tempDir, "appdata"))
        vaultDir = File(tempDir, "vault").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun indexStoreTransactionsRoundTripOnDesktopJvm() = runBlocking {
        val db = IndexDatabase.build(appPaths)
        try {
            val store = IndexStore(db, NoteFiles())
            val vault = Vault(VaultId("v-desktop"), vaultDir.absolutePath)

            val alphaText = "# Alpha\n\nBody with #kotlin and [[Beta]]."
            val betaText = "# Beta\n\nSecond note with #kmp."

            store.apply(
                NoteChange(
                    vault = vault,
                    changed = listOf(
                        ChangedNote(
                            path = NotePath("alpha.md"),
                            written = WrittenContent(
                                text = alphaText,
                                fingerprint = FileFingerprint(alphaText.toByteArray().size.toLong(), 1000L),
                            ),
                        ),
                        ChangedNote(
                            path = NotePath("beta.md"),
                            written = WrittenContent(
                                text = betaText,
                                fingerprint = FileFingerprint(betaText.toByteArray().size.toLong(), 2000L),
                            ),
                        ),
                    ),
                ),
            )

            val loaded = store.load(vault.id).associateBy { it.id.path.relativePath }
            assertEquals(2, loaded.size)
            assertEquals("Alpha", loaded["alpha.md"]?.title)
            assertEquals(listOf("kotlin"), loaded["alpha.md"]?.tags)
            assertEquals(listOf("Beta"), loaded["alpha.md"]?.links)

            val listing = store.loadListing(vault.id)
            assertEquals(2, listing.size)

            val hints = store.linkHints(vault.id)
            assertEquals(listOf("Beta"), hints[NotePath("alpha.md")]?.links)

            val snapshot = store.loadWikiSnapshot(vault.id)
            val betaContext = snapshot.context(NoteId(vault.id, NotePath("beta.md")))
            assertEquals(1, betaContext.backlinks.size)

            val currentVersion = store.version(vault.id)
            assertFalse(store.applyIfVersion(vault, IndexDelta(vault.id, removed = listOf(NotePath("beta.md"))), currentVersion - 1))
            assertTrue(store.applyIfVersion(vault, IndexDelta(vault.id, removed = listOf(NotePath("beta.md"))), currentVersion))
            assertEquals(1, store.load(vault.id).size)

            db.close()
            try {
                store.apply(
                    NoteChange(
                        vault = vault,
                        changed = listOf(
                            ChangedNote(
                                path = NotePath("gamma.md"),
                                written = WrittenContent("# Gamma", FileFingerprint(7L, 3000L)),
                            ),
                        ),
                    ),
                )
                fail("Expected closed database write to fail")
            } catch (_: IllegalStateException) {
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun searchAndSyncDatabasesRoundTripOnDesktopJvm() = runBlocking {
        val searchDb = SearchDatabase.build(appPaths)
        val syncDb = SyncDatabase.build(appPaths)
        try {
            searchDb.history().upsert(SearchHistoryEntity("v1", "k1", "kotlin", 10L))
            searchDb.history().upsert(SearchHistoryEntity("v1", "k2", "room", 20L))
            assertEquals(listOf("room", "kotlin"), searchDb.history().recent("v1", 10))
            searchDb.history().prune("v1", 1)
            assertEquals(listOf("room"), searchDb.history().recent("v1", 10))

            assertTrue(searchDb.weaveFeedback().togglePin("v1", "a.md", "b.md", "pinned", 100L))
            assertEquals("pinned", searchDb.weaveFeedback().stateOf("v1", "a.md", "b.md"))
            assertFalse(searchDb.weaveFeedback().togglePin("v1", "a.md", "b.md", "pinned", 200L))

            val syncDao = syncDb.syncStateDao()
            syncDao.applyBaselineDelta(
                vaultId = "v1",
                targetKey = "s3://bucket/prefix",
                upserts = listOf(
                    SyncEntryEntity(
                        vaultId = "v1",
                        targetKey = "s3://bucket/prefix",
                        path = "note.md",
                        localSha256 = "abc123",
                        localSizeBytes = 42L,
                        localModifiedAtMillis = 1234L,
                        remoteEtag = "\"etag-1\"",
                        remoteSizeBytes = 42L,
                        remoteModifiedAtMillis = 1234L,
                        syncedAtMillis = 5678L,
                    ),
                ),
                deletes = emptyList(),
            )
            assertEquals(1, syncDao.entriesFor("v1", "s3://bucket/prefix").size)

            syncDao.upsertVaultState(
                SyncVaultStateEntity(
                    vaultId = "v1",
                    targetKey = "s3://bucket/prefix",
                    hasCompletedInitialSync = true,
                    lastSyncAtMillis = 5678L,
                    lastOutcome = "SUCCESS",
                    lastUploaded = 1,
                    lastDownloaded = 0,
                    lastDeletedLocal = 0,
                    lastDeletedRemote = 0,
                    lastConflicts = 0,
                    lastFailed = 0,
                    lastSkipped = 0,
                    lastErrorMessage = null,
                ),
            )
            assertEquals("SUCCESS", syncDao.getVaultState("v1", "s3://bucket/prefix")?.lastOutcome)
        } finally {
            searchDb.close()
            syncDb.close()
        }
    }
}

package com.example.looma.core.index

import android.app.Application
import android.os.Environment
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.ChangedNote
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.WrittenContent
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class IndexProjectionAndWikiDeltaRegressionTest {
    private lateinit var app: Application
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private val executedSql = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        db = Room.inMemoryDatabaseBuilder(app, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryCallback(
                RoomDatabase.QueryCallback { sql, _ -> executedSql += sql },
                Runnable::run,
            )
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-proj-${UUID.randomUUID()}").apply {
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
    fun loadCachedAndVaultScannerDoNotQueryNoteLink() = runBlocking {
        val storage = VaultStorageAccess(app)
        val vaults = VaultRepository(app, storage, scope)
        assertNull(vaults.connect(vaultDir))
        val vault = vaults.requireCurrentVault()

        val files = NoteFiles()
        val store = IndexStore(db, files)
        val noteStore = NoteStore(vaults, store)
        val scanner = VaultScanner(store, files)

        writeAndSeed(store, vault, "a.md", "# Alpha\nBody with #work\n[[b]]")
        writeAndSeed(store, vault, "b.md", "# Beta\nBody with #home\n[[a]]")

        executedSql.clear()
        val noteIndex = NoteIndex(store, files, vaults, noteStore, scope)
        val cached = noteIndex.loadCached()
        assertNotNull(cached)
        assertEquals(2, cached!!.items.size)
        assertEquals(setOf("Alpha", "Beta"), cached.items.map { it.title }.toSet())
        assertEquals(setOf("work"), cached.items.first { it.id.path == NotePath("a.md") }.tags)
        assertTrue(
            "loadCached must not query note_link, saw: $executedSql",
            executedSql.none { it.contains("note_link", ignoreCase = true) },
        )

        executedSql.clear()
        val scanned = scanner.scan(vault)
        assertEquals(2, scanned.notes.size)
        assertTrue(
            "VaultScanner.scan must not query note_link, saw: $executedSql",
            executedSql.none { it.contains("note_link", ignoreCase = true) },
        )
    }

    @Test
    fun linkHintsSkipsNoteTagAndUnneededColumns() = runBlocking {
        val files = NoteFiles()
        val store = IndexStore(db, files)
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)

        File(vaultDir, "cover.png").writeBytes(byteArrayOf(1, 2, 3))
        writeAndSeed(store, vault, "a.md", "# Alpha\n![cover](cover.png)\n#tag1 #tag2\n[[b]]")
        writeAndSeed(store, vault, "b.md", "# Beta\n#tag3")

        executedSql.clear()
        val hints = store.linkHints(vault.id)

        assertEquals(2, hints.size)
        val hintA = hints.getValue(NotePath("a.md"))
        assertEquals(listOf("b"), hintA.links)
        assertTrue(hintA.hasCover)
        val hintB = hints.getValue(NotePath("b.md"))
        assertEquals(emptyList<String>(), hintB.links)
        assertFalse(hintB.hasCover)

        assertTrue(
            "linkHints must not query note_tag, saw: $executedSql",
            executedSql.none { it.contains("note_tag", ignoreCase = true) },
        )
        val indexedNoteQuery = executedSql.single {
            it.trimStart().startsWith("SELECT", ignoreCase = true) && it.contains("indexed_note", ignoreCase = true)
        }
        assertFalse("linkHints must not select title: $indexedNoteQuery", indexedNoteQuery.contains("title"))
        assertFalse("linkHints must not select snippet: $indexedNoteQuery", indexedNoteQuery.contains("snippet"))
    }

    @Test
    fun wikiContextHydratesNarrowlyAndPatchesWithoutQueriesAfterEdits() = runBlocking {
        val files = NoteFiles()
        val store = IndexStore(db, files)
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)

        writeAndSeed(store, vault, "a.md", "# Alpha\n#t1\n[[b]]")
        writeAndSeed(store, vault, "b.md", "# Beta\n#t2")
        writeAndSeed(store, vault, "c.md", "# Gamma\n#t3")

        val idA = NoteId(vault.id, NotePath("a.md"))
        val idB = NoteId(vault.id, NotePath("b.md"))
        val idC = NoteId(vault.id, NotePath("c.md"))

        executedSql.clear()
        val coldContext = store.wikiContext(idB)
        assertEquals(listOf(idA), coldContext.backlinks.map { it.id })
        assertEquals(listOf("Alpha"), coldContext.backlinks.map { it.title })
        assertTrue(
            "cold wikiContext must not query note_tag, saw: $executedSql",
            executedSql.none { it.contains("note_tag", ignoreCase = true) },
        )
        val wikiNoteQuery = executedSql.single {
            it.trimStart().startsWith("SELECT", ignoreCase = true) && it.contains("indexed_note", ignoreCase = true)
        }
        assertFalse("wiki projection must omit snippet: $wikiNoteQuery", wikiNoteQuery.contains("snippet"))
        assertFalse("wiki projection must omit coverPath: $wikiNoteQuery", wikiNoteQuery.contains("coverPath"))
        assertFalse("wiki projection must omit modifiedAt: $wikiNoteQuery", wikiNoteQuery.contains("modifiedAt"))
        assertFalse("wiki projection must omit sizeBytes: $wikiNoteQuery", wikiNoteQuery.contains("sizeBytes"))

        // 1. Single-note title edit
        writeAndSeed(store, vault, "a.md", "# Alpha Renamed\n#t1\n[[b]]")
        executedSql.clear()
        val afterTitleEdit = store.wikiContext(idB)
        assertEquals(emptyList<String>(), appSelectQueries())
        assertEquals(listOf("Alpha Renamed"), afterTitleEdit.backlinks.map { it.title })

        // 2. Single-note link edit (switch link from [[b]] to [[c]])
        writeAndSeed(store, vault, "a.md", "# Alpha Renamed\n#t1\n[[c]]")
        executedSql.clear()
        val bAfterLinkEdit = store.wikiContext(idB)
        val cAfterLinkEdit = store.wikiContext(idC)
        val aAfterLinkEdit = store.wikiContext(idA)
        assertEquals(emptyList<String>(), appSelectQueries())
        assertTrue(bAfterLinkEdit.backlinks.isEmpty())
        assertEquals(listOf(idA), cAfterLinkEdit.backlinks.map { it.id })
        assertEquals(idC, aAfterLinkEdit.resolve("c"))

        // 3. Single-note delete commit
        store.apply(NoteChange(vault, removed = listOf(NotePath("a.md"))))
        executedSql.clear()
        val cAfterDelete = store.wikiContext(idC)
        assertEquals(emptyList<String>(), appSelectQueries())
        assertTrue(cAfterDelete.backlinks.isEmpty())
        assertFalse(cAfterDelete.linkables.any { it.id == idA })
    }

    private fun appSelectQueries(): List<String> =
        executedSql.filter { sql ->
            val trimmed = sql.trimStart()
            trimmed.startsWith("SELECT", ignoreCase = true) &&
                !trimmed.contains("room_table_modification_log", ignoreCase = true) &&
                !trimmed.contains("room_master_table", ignoreCase = true)
        }

    @Test
    fun noteTagQueryUsesCompositeIndexWithoutTempBTreeSort() = runBlocking {
        val files = NoteFiles()
        val store = IndexStore(db, files)
        val vault = Vault(VaultId("v1"), vaultDir.absolutePath)
        writeAndSeed(store, vault, "a.md", "# Alpha\n#one #two #three")

        val planDetails = mutableListOf<String>()
        db.openHelper.readableDatabase.query(
            "EXPLAIN QUERY PLAN SELECT * FROM note_tag WHERE vaultId = ? ORDER BY notePath, ordinal",
            arrayOf(vault.id.value),
        ).use { cursor ->
            val detailIdx = cursor.getColumnIndex("detail")
            while (cursor.moveToNext()) {
                planDetails += cursor.getString(if (detailIdx >= 0) detailIdx else cursor.columnCount - 1)
            }
        }

        val combined = planDetails.joinToString("\n")
        assertTrue(
            "Expected query plan to use composite index index_note_tag_vaultId_notePath_ordinal, got:\n$combined",
            combined.contains("index_note_tag_vaultId_notePath_ordinal", ignoreCase = true),
        )
        assertFalse(
            "Expected query plan without temporary B-tree sort, got:\n$combined",
            combined.contains("TEMP B-TREE", ignoreCase = true),
        )
    }

    private suspend fun writeAndSeed(store: IndexStore, vault: Vault, relativePath: String, text: String) {
        val file = File(vaultDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(text)
        store.apply(
            NoteChange(
                vault = vault,
                changed = listOf(
                    ChangedNote(
                        path = NotePath(relativePath),
                        written = WrittenContent(
                            text = text,
                            fingerprint = FileFingerprint(file.length(), file.lastModified()),
                        ),
                    ),
                ),
            ),
        )
    }
}

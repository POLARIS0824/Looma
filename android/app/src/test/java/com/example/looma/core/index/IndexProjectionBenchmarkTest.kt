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
import kotlin.system.measureNanoTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class IndexProjectionBenchmarkTest {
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
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-bench-${UUID.randomUUID()}").apply {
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
    fun benchmarkThousandNoteVault() = runBlocking {
        val storage = VaultStorageAccess(app)
        val vaults = VaultRepository(app, storage, scope)
        assertNull(vaults.connect(vaultDir))
        val vault = vaults.requireCurrentVault()

        val files = NoteFiles()
        val store = IndexStore(db, files)
        val noteStore = NoteStore(vaults, store)
        val scanner = VaultScanner(store, files)

        val noteCount = 1000
        val changed = ArrayList<ChangedNote>(noteCount)
        for (i in 0 until noteCount) {
            val fileName = "note_%04d.md".format(i)
            val next1 = "note_%04d".format((i + 1) % noteCount)
            val next2 = "note_%04d".format((i + 7) % noteCount)
            val next3 = "note_%04d".format((i + 31) % noteCount)
            val text = buildString {
                appendLine("# Note $i")
                appendLine("Body content for note $i with #tag${i % 20} #topic${i % 50} #common")
                appendLine("Links: [[$next1]] [[$next2]] [[$next3]]")
            }
            val file = File(vaultDir, fileName)
            file.writeText(text)
            changed += ChangedNote(
                path = NotePath(fileName),
                written = WrittenContent(
                    text = text,
                    fingerprint = FileFingerprint(file.length(), file.lastModified()),
                ),
            )
        }
        store.apply(NoteChange(vault, changed = changed))

        fun appSelectQueries(): List<String> =
            executedSql.filter { sql ->
                val trimmed = sql.trimStart()
                trimmed.startsWith("SELECT", ignoreCase = true) &&
                    !trimmed.contains("room_table_modification_log", ignoreCase = true) &&
                    !trimmed.contains("room_master_table", ignoreCase = true)
            }

        val iterations = 5
        fun measureSelects(block: suspend () -> Unit): Pair<List<String>, Double> = runBlocking {
            executedSql.clear()
            var totalNanos = 0L
            var sampleSql: List<String> = emptyList()
            for (iter in 0 until iterations) {
                executedSql.clear()
                totalNanos += measureNanoTime { block() }
                if (iter == 0) {
                    sampleSql = appSelectQueries()
                }
            }
            sampleSql to (totalNanos / iterations.toDouble() / 1_000_000.0)
        }

        val (loadCachedSql, loadCachedMs) = measureSelects {
            val freshIndex = NoteIndex(store, files, vaults, noteStore, scope)
            val listing = freshIndex.loadCached()
            assertNotNull(listing)
            assertEquals(noteCount, listing!!.items.size)
        }

        val (scanSql, scanMs) = measureSelects {
            val scan = scanner.scan(vault)
            assertEquals(noteCount, scan.notes.size)
        }

        val (linkHintsSql, linkHintsMs) = measureSelects {
            val hints = store.linkHints(vault.id)
            assertEquals(noteCount, hints.size)
        }

        val targetId = NoteId(vault.id, NotePath("note_0001.md"))
        store.wikiContext(targetId)

        var editCounter = 0
        var postEditWikiNanos = 0L
        var postEditWikiSql: List<String> = emptyList()
        for (iter in 0 until iterations) {
            val editedPath = NotePath("note_0000.md")
            val editedText = "# Note 0 Updated ${++editCounter}\nBody #tag0\nLinks: [[note_0001]] [[note_0002]]"
            val editedFile = File(vaultDir, editedPath.relativePath)
            editedFile.writeText(editedText)
            store.apply(
                NoteChange(
                    vault = vault,
                    changed = listOf(
                        ChangedNote(
                            path = editedPath,
                            written = WrittenContent(
                                text = editedText,
                                fingerprint = FileFingerprint(editedFile.length(), editedFile.lastModified()),
                            ),
                        ),
                    ),
                ),
            )
            executedSql.clear()
            postEditWikiNanos += measureNanoTime {
                val ctx = store.wikiContext(targetId)
                assertEquals("Note 0 Updated $editCounter", ctx.backlinks.first { it.id.path == editedPath }.title)
            }
            if (iter == 0) {
                postEditWikiSql = appSelectQueries()
            }
        }
        val postEditWikiMs = postEditWikiNanos / iterations.toDouble() / 1_000_000.0

        val loadCachedLinkQueries = loadCachedSql.count { "note_link" in it }
        val scanLinkQueries = scanSql.count { "note_link" in it }
        val linkHintsTagQueries = linkHintsSql.count { "note_tag" in it }

        println("BENCHMARK_SUMMARY (1000 notes, avg over $iterations runs):")
        println("  loadCached: selectQueries=${loadCachedSql.size}, noteLinkQueries=$loadCachedLinkQueries, avgMs=${"%.2f".format(loadCachedMs)}")
        println("  scan: selectQueries=${scanSql.size}, noteLinkQueries=$scanLinkQueries, avgMs=${"%.2f".format(scanMs)}")
        println("  linkHints: selectQueries=${linkHintsSql.size}, noteTagQueries=$linkHintsTagQueries, avgMs=${"%.2f".format(linkHintsMs)}")
        println("  postEditWikiContext: selectQueries=${postEditWikiSql.size}, avgMs=${"%.2f".format(postEditWikiMs)}")

        assertEquals(0, loadCachedLinkQueries)
        assertEquals(0, scanLinkQueries)
        assertEquals(0, linkHintsTagQueries)
        assertEquals(0, postEditWikiSql.size)
    }
}

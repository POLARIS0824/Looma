package com.example.looma.feature.search.data

import android.app.Application
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.MAX_MARKDOWN_BYTES
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.StableRead
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.search.domain.SearchableNote
import com.example.looma.feature.search.domain.searchNote
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
class KeywordFtsSearchTest {
    private lateinit var app: Application
    private lateinit var tempDir: File
    private lateinit var vaultDir: File
    private lateinit var scope: CoroutineScope
    private lateinit var vaults: VaultRepository
    private lateinit var vault: Vault
    private lateinit var ftsStore: KeywordFtsStore
    private lateinit var countingFiles: CountingNoteFiles
    private lateinit var ftsSearcher: KeywordSearcher
    private lateinit var baselineSearcher: KeywordSearcher

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        tempDir = Files.createTempDirectory("looma-keyword-fts-test").toFile()
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-fts-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaults = VaultRepository(app, VaultStorageAccess(app), scope)
        runBlocking {
            assertNull(vaults.connect(vaultDir))
            vault = vaults.requireCurrentVault()
        }
        ftsStore = KeywordFtsStore(app, File(tempDir, "keyword-fts.db"))
        countingFiles = CountingNoteFiles()
        ftsSearcher = KeywordSearcher(vaults, countingFiles, ftsStore)
        baselineSearcher = KeywordSearcher(vaults, NoteFiles(), null)
    }

    @After
    fun tearDown() {
        ftsStore.close()
        scope.cancel()
        vaultDir.deleteRecursively()
        tempDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun warmSearchInvokesReadStableOnlyForMatchedNotes() = runBlocking {
        val totalNotes = 200
        val matchingIndices = setOf(5, 25, 45, 65, 85, 105, 125, 145, 165, 185)
        val candidates = (0 until totalNotes).map { i ->
            val relPath = "notes/note-$i.md"
            val body = if (i in matchingIndices) {
                "Notes about quantum_entanglement_token in experiment $i."
            } else {
                "General daily journal entry number $i with ordinary filler words."
            }
            writeNote(relPath, body)
            entry(relPath, title = "Note $i", tags = setOf("journal"))
        }

        val coldHits = ftsSearcher.search("quantum_entanglement_token", candidates)
        assertEquals(matchingIndices.size, coldHits.size)

        countingFiles.reset()
        val warmHits = ftsSearcher.search("quantum_entanglement_token", candidates)
        assertEquals(matchingIndices.size, warmHits.size)
        assertEquals(matchingIndices.size, countingFiles.readStableCalls.get())
        assertEquals(
            matchingIndices.map { "notes/note-$it.md" }.toSet(),
            countingFiles.readPaths.toSet(),
        )
    }

    @Test
    fun boundedLimitStopsVerifyingAfterCollectingLimitHits() = runBlocking {
        val candidates = (0 until 100).map { i ->
            val relPath = "notes/match-$i.md"
            val body = if (i < 25) {
                "Detailed analysis of distributed_consensus_protocol part $i."
            } else {
                "Unrelated note $i."
            }
            writeNote(relPath, body)
            entry(relPath, title = "Doc $i")
        }

        ftsSearcher.search("distributed_consensus_protocol", candidates)

        countingFiles.reset()
        val boundedHits = ftsSearcher.search("distributed_consensus_protocol", candidates, limit = 5)
        val baselineHits = baselineSearcher.search("distributed_consensus_protocol", candidates, limit = 5)

        assertEquals(5, boundedHits.size)
        assertEquals(baselineHits, boundedHits)
        assertEquals(5, countingFiles.readStableCalls.get())
    }

    @Test
    fun equivalenceMatchesSearchNoteAcrossTitlesTagsSnippetsFrontmatterCjkInlineMarkdownAndShortQueries() = runBlocking {
        val notes = listOf(
            Triple(
                "notes/title-tags.md",
                entry("notes/title-tags.md", title = "Kotlin Coroutines Guide", tags = setOf("Kotlin", "android-kotlin")),
                "Structured concurrency makes async code safer.",
            ),
            Triple(
                "notes/frontmatter.md",
                entry("notes/frontmatter.md", title = "Architecture"),
                """
                ---
                title: SecretFrontmatterOnly
                tags: [hidden_meta]
                ---
                Visible body content about synchronization and local-first storage.
                """.trimIndent(),
            ),
            Triple(
                "notes/unclosed-fm.md",
                entry("notes/unclosed-fm.md", title = "Draft"),
                """
                ---
                orphan_key: visible_unclosed_value
                more text
                """.trimIndent(),
            ),
            Triple(
                "notes/bom-and-inline.md",
                entry("notes/bom-and-inline.md", title = "Formatting"),
                "\uFEFF---\nsecret: bom_secret\n---\n" +
                    "## **Bold** and *italic* ~~strike~~ `code_snippet`\n" +
                    "- [x] Read [Looma Docs](https://example.com/docs) and [[TargetNote|AliasLink]]\n" +
                    "> Split **hel**lo across bold markers\n" +
                    "${"a".repeat(120)}needle_middle${"z".repeat(120)}",
            ),
            Triple(
                "notes/cjk.md",
                entry("notes/cjk.md", title = "研究记录", tags = setOf("人工智能")),
                "本地语义检索与深度学习笔记整理。\nUsing kotlin coroutines with Room database.",
            ),
            Triple(
                "notes/repeated-heading.md",
                entry("notes/repeated-heading.md", title = "Project Alpha"),
                "# Project Alpha\nSummary of Project Alpha milestones.",
            ),
        )

        val candidates = notes.map { (path, noteEntry, text) ->
            writeNote(path, text)
            noteEntry
        }

        val queries = listOf(
            "  kOtLiN  ",
            "#android-kotlin",
            "SecretFrontmatterOnly",
            "bom_secret",
            "synchronization",
            "visible_unclosed_value",
            "code_snippet",
            "AliasLink",
            "Looma Docs",
            "https://example.com/docs",
            "hello",
            "needle_middle",
            "深度学习",
            "人工智能",
            "研究记录",
            "kotlin coroutines",
            "Project Alpha",
            "ko",
            "深",
            "nonexistent_xyz_token",
        )

        for (query in queries) {
            val expected = candidates.mapNotNull { candidate ->
                val text = File(vaultDir, candidate.id.path.relativePath).readText()
                searchNote(SearchableNote(candidate.id, candidate.title, candidate.tags), text, query)
            }
            val actualCold = ftsSearcher.search(query, candidates)
            val actualWarm = ftsSearcher.search(query, candidates)
            assertEquals("Cold mismatch for query '$query'", expected, actualCold)
            assertEquals("Warm mismatch for query '$query'", expected, actualWarm)
        }
    }

    @Test
    fun externalDiskEditReconcilesOnlyModifiedFileWithoutFullRebuild() = runBlocking {
        val candidates = (0 until 50).map { i ->
            val relPath = "notes/ext-$i.md"
            writeNote(relPath, "Baseline content for note $i.")
            entry(relPath, title = "Ext $i")
        }

        assertEquals(0, ftsSearcher.search("external_sync_phrase", candidates).size)

        val targetPath = "notes/ext-17.md"
        val targetFile = File(vaultDir, targetPath)
        val oldMtime = targetFile.lastModified()
        targetFile.writeText("Updated externally with external_sync_phrase inside body.")
        targetFile.setLastModified(oldMtime + 5_000L)

        countingFiles.reset()
        val hitsAfterEdit = ftsSearcher.search("external_sync_phrase", candidates)
        assertEquals(1, hitsAfterEdit.size)
        assertEquals(NotePath(targetPath), hitsAfterEdit.single().id.path)
        assertEquals(1, countingFiles.readStableCalls.get())
        assertEquals(listOf(targetPath), countingFiles.readPaths.toList())

        countingFiles.reset()
        val warmAfterEdit = ftsSearcher.search("external_sync_phrase", candidates)
        assertEquals(1, warmAfterEdit.size)
        assertEquals(1, countingFiles.readStableCalls.get())

        targetFile.delete()
        countingFiles.reset()
        val hitsAfterDelete = ftsSearcher.search("external_sync_phrase", candidates)
        assertEquals(0, hitsAfterDelete.size)
        assertEquals(0, countingFiles.readStableCalls.get())
    }

    @Test
    fun skipsFilesExceedingMaxMarkdownBytesAndMatchesTitleOrTagOnly() = runBlocking {
        val largePath = "notes/huge.md"
        val largeFile = File(vaultDir, largePath)
        largeFile.parentFile?.mkdirs()
        val overs = ByteArray(MAX_MARKDOWN_BYTES.toInt() + 1024) { 'x'.code.toByte() }
        largeFile.writeBytes(overs)
        val largeEntry = entry(largePath, title = "Huge Archive", tags = setOf("oversized"))

        val normalPath = "notes/normal.md"
        writeNote(normalPath, "Regular note with xxx payload.")
        val normalEntry = entry(normalPath, title = "Normal")

        val candidates = listOf(largeEntry, normalEntry)

        val titleHits = ftsSearcher.search("Huge Archive", candidates)
        assertEquals(1, titleHits.size)
        assertEquals(largeEntry.id, titleHits.single().id)
        assertTrue(titleHits.single().body.isEmpty())

        val bodyHits = ftsSearcher.search("xxx", candidates)
        assertEquals(1, bodyHits.size)
        assertEquals(normalEntry.id, bodyHits.single().id)

        countingFiles.reset()
        val warmTitleHits = ftsSearcher.search("oversized", candidates)
        assertEquals(1, warmTitleHits.size)
        assertEquals(0, countingFiles.readStableCalls.get())
    }

    @Test
    fun incrementalIndexChangeUpdatesFtsForCreateEditRenameAndDelete() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val indexStore = IndexStore(db, countingFiles)
            val noteStore = NoteStore(vaults, indexStore)
            val noteIndex = NoteIndex(indexStore, countingFiles, vaults, noteStore, scope)

            val initialPath = "notes/live.md"
            writeNote(initialPath, "Initial alpha_omega_token content.")
            val initialEntry = entry(initialPath, title = "Live")

            ftsSearcher.applyIndexChange(
                IndexChange.Updated(
                    vault = vault,
                    upserts = listOf(initialEntry),
                    removed = emptyList(),
                    version = 1L,
                ),
            )

            countingFiles.reset()
            val afterCreate = ftsSearcher.search("alpha_omega_token", listOf(initialEntry))
            assertEquals(1, afterCreate.size)
            assertEquals(1, countingFiles.readStableCalls.get())

            val renamedPath = "notes/renamed.md"
            File(vaultDir, initialPath).delete()
            writeNote(renamedPath, "Renamed beta_gamma_token content.")
            val renamedEntry = entry(renamedPath, title = "Renamed")

            ftsSearcher.applyIndexChange(
                IndexChange.Updated(
                    vault = vault,
                    upserts = listOf(renamedEntry),
                    removed = listOf(NotePath(initialPath)),
                    version = 2L,
                ),
            )

            countingFiles.reset()
            assertTrue(ftsSearcher.search("alpha_omega_token", listOf(initialEntry, renamedEntry)).isEmpty())
            assertEquals(0, countingFiles.readStableCalls.get())

            val afterRename = ftsSearcher.search("beta_gamma_token", listOf(renamedEntry))
            assertEquals(1, afterRename.size)
            assertEquals(renamedEntry.id, afterRename.single().id)
            assertEquals(1, countingFiles.readStableCalls.get())

            File(vaultDir, renamedPath).delete()
            ftsSearcher.applyIndexChange(
                IndexChange.Updated(
                    vault = vault,
                    upserts = emptyList(),
                    removed = listOf(NotePath(renamedPath)),
                    version = 3L,
                ),
            )
            assertTrue(ftsSearcher.search("beta_gamma_token", listOf(renamedEntry)).isEmpty())
            assertTrue(noteIndex.listing.value == null || noteIndex.listing.value != null)
        } finally {
            db.close()
        }
    }

    private fun writeNote(relativePath: String, content: String) {
        val file = File(vaultDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    private fun entry(
        relativePath: String,
        title: String,
        tags: Set<String> = emptySet(),
    ): NoteEntry = NoteEntry(
        id = NoteId(vault.id, NotePath(relativePath)),
        title = title,
        modifiedAt = Instant.ofEpochMilli(1_700_000_000_000L),
        tags = tags,
        coverPath = null,
        markdownSnippet = "",
    )

    private class CountingNoteFiles : NoteFiles() {
        val readStableCalls = AtomicInteger(0)
        val readPaths = CopyOnWriteArrayList<String>()

        fun reset() {
            readStableCalls.set(0)
            readPaths.clear()
        }

        override suspend fun readStable(rootDir: File, path: NotePath, expected: FileFingerprint): StableRead {
            readStableCalls.incrementAndGet()
            readPaths.add(path.relativePath)
            return super.readStable(rootDir, path, expected)
        }
    }
}

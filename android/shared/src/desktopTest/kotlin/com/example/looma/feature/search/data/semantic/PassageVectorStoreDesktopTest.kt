package com.example.looma.feature.search.data.semantic

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import com.example.looma.feature.search.domain.SemanticChunk
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class PassageVectorStoreDesktopTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("looma-vector-store-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun batchWritePruneAndRankWithBundledSqliteDriver() = runBlocking {
        val dbFile = File(tempDir, "semantic/passages.db")
        val store = PassageVectorStore(dbFile)
        val vault = VaultId("v1")
        val primaryId = NoteId(vault, NotePath("notes/primary.md"))
        val retiredId = NoteId(vault, NotePath("notes/retired.md"))
        try {
            val chunks = (0 until 40).map { i ->
                SemanticChunk(
                    start = i * 10,
                    end = i * 10 + 9,
                    section = "Section $i",
                )
            }

            store.replace(
                id = primaryId,
                revision = NoteRevision.Known("rev-primary"),
                fingerprint = FileFingerprint(400L, 1000L),
                chunks = chunks,
                key = { "k-${it.start}" },
                vector = { chunk, _ ->
                    if (chunk.start == 70) unitVector(0) else unitVector(1)
                },
            )

            store.replace(
                id = retiredId,
                revision = NoteRevision.Known("rev-retired"),
                fingerprint = FileFingerprint(100L, 2000L),
                chunks = listOf(SemanticChunk(0, 12, "Old")),
                key = { "old-0" },
                vector = { _, _ -> unitVector(2) },
            )

            val rankedBeforePrune = store.rank(
                vaultId = vault,
                query = unitVector(0),
                limit = 5,
            )
            assertTrue(rankedBeforePrune.isNotEmpty())
            assertEquals(primaryId, rankedBeforePrune.first().id)
            assertEquals("Section 7", rankedBeforePrune.first().section)
            assertTrue(rankedBeforePrune.first().score > 0.99)

            store.prune(vault, setOf(primaryId))
            val retiredRank = store.rank(
                vaultId = vault,
                query = unitVector(2),
                limit = 5,
            )
            assertTrue(retiredRank.none { it.id == retiredId })
            assertTrue(store.isCacheWarm(vault))
        } finally {
            store.close()
        }
    }

    @Test
    fun unsupportedSchemaVersionThrows() {
        val dbFile = File(tempDir, "bad-version.db")
        BundledSQLiteDriver().open(dbFile.absolutePath).use { conn ->
            conn.execSQL("PRAGMA user_version = 99")
        }
        val store = PassageVectorStore(dbFile)
        try {
            store.rank(VaultId("v1"), unitVector(0), limit = 1)
            fail("Expected unsupported schema version to throw")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("Unsupported vector database version"))
        } finally {
            store.close()
        }
    }

    private fun unitVector(hotIndex: Int): FloatArray = FloatArray(PassageVectorStore.VECTOR_DIMENSIONS).also { arr ->
        arr[hotIndex] = 1.0f
    }
}

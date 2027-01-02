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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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

    @Test
    fun supportsNon768DimensionsIncludingNonMultipleOfFour() = runBlocking {
        for (dims in listOf(1024, 10)) {
            val dbFile = File(tempDir, "semantic/passages-$dims.db")
            val store = PassageVectorStore(dbFile)
            val vault = VaultId("v-$dims")
            val firstId = NoteId(vault, NotePath("notes/first.md"))
            val secondId = NoteId(vault, NotePath("notes/second.md"))
            try {
                store.replace(
                    id = firstId,
                    revision = NoteRevision.Known("rev-1"),
                    fingerprint = FileFingerprint(100L, 1000L),
                    chunks = listOf(SemanticChunk(0, 10, "Primary")),
                    key = { "k1" },
                    vector = { _, _ -> unitVector(0, dims) },
                    dimensions = dims,
                )
                store.replace(
                    id = secondId,
                    revision = NoteRevision.Known("rev-2"),
                    fingerprint = FileFingerprint(100L, 1000L),
                    chunks = listOf(SemanticChunk(0, 10, "Secondary")),
                    key = { "k2" },
                    vector = { _, _ -> unitVector(dims - 1, dims) },
                    dimensions = dims,
                )

                val cold = store.rank(vaultId = vault, query = unitVector(dims - 1, dims), limit = 2)
                assertEquals(2, cold.size)
                assertEquals(secondId, cold.first().id)
                assertTrue(cold.first().score > 0.99)
                assertTrue(store.isCacheWarm(vault))

                val warm = store.rank(vaultId = vault, query = unitVector(0, dims), limit = 2)
                assertEquals(2, warm.size)
                assertEquals(firstId, warm.first().id)
                assertTrue(warm.first().score > 0.99)

                val exact = store.rankExactScan(vaultId = vault, query = unitVector(dims - 1, dims), limit = 2)
                assertEquals(secondId, exact.first().id)
            } finally {
                store.close()
            }
        }
    }

    @Test
    fun rankThrowsOnStoredVsQueryDimensionMismatch() = runBlocking {
        val dbFile = File(tempDir, "semantic/mismatch.db")
        val store = PassageVectorStore(dbFile)
        val vault = VaultId("v-mismatch")
        val noteId = NoteId(vault, NotePath("notes/doc.md"))
        try {
            store.replace(
                id = noteId,
                revision = NoteRevision.Known("rev-1"),
                fingerprint = FileFingerprint(100L, 1000L),
                chunks = listOf(SemanticChunk(0, 10, "Intro")),
                key = { "k1" },
                vector = { _, _ -> unitVector(0, 1024) },
                dimensions = 1024,
            )

            try {
                store.rank(vaultId = vault, query = unitVector(0, 768), limit = 5)
                fail("Expected cold rank dimension mismatch to throw")
            } catch (e: VectorDimensionMismatchException) {
                assertEquals(1024, e.storedDimensions)
                assertEquals(768, e.queryDimensions)
            }

            val warmHits = store.rank(vaultId = vault, query = unitVector(0, 1024), limit = 5)
            assertEquals(1, warmHits.size)
            assertTrue(store.isCacheWarm(vault))

            try {
                store.rank(vaultId = vault, query = unitVector(0, 768), limit = 5)
                fail("Expected warm rank dimension mismatch to throw")
            } catch (e: VectorDimensionMismatchException) {
                assertEquals(1024, e.storedDimensions)
                assertEquals(768, e.queryDimensions)
            }

            try {
                store.rankExactScan(vaultId = vault, query = unitVector(0, 768), limit = 5)
                fail("Expected exact scan dimension mismatch to throw")
            } catch (e: VectorDimensionMismatchException) {
                assertEquals(1024, e.storedDimensions)
                assertEquals(768, e.queryDimensions)
            }
        } finally {
            store.close()
        }
    }

    @Test
    fun concurrentOpenOnFreshDatabaseInitializesWithoutBusyOrDuplicateSchemaError() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            repeat(10) { attempt ->
                val dbFile = File(tempDir, "concurrent/passages-$attempt.db")
                val vault = VaultId("v-concurrent-$attempt")
                val storeA = PassageVectorStore(dbFile)
                val storeB = PassageVectorStore(dbFile)
                val ready = CountDownLatch(2)
                val go = CountDownLatch(1)
                try {
                    val futureA = executor.submit {
                        ready.countDown()
                        assertTrue(go.await(5, TimeUnit.SECONDS))
                        storeA.enabled(vault)
                    }
                    val futureB = executor.submit {
                        ready.countDown()
                        assertTrue(go.await(5, TimeUnit.SECONDS))
                        storeB.complete(vault)
                        storeB.enable(vault)
                    }
                    assertTrue(ready.await(5, TimeUnit.SECONDS))
                    go.countDown()
                    futureA.get(10, TimeUnit.SECONDS)
                    futureB.get(10, TimeUnit.SECONDS)
                    assertTrue(storeA.enabled(vault))
                } finally {
                    storeA.close()
                    storeB.close()
                }
            }
        } finally {
            executor.shutdownNow()
        }
    }

    private fun unitVector(
        hotIndex: Int,
        dimensions: Int = PassageVectorStore.VECTOR_DIMENSIONS,
    ): FloatArray = FloatArray(dimensions).also { arr ->
        arr[hotIndex] = 1.0f
    }
}

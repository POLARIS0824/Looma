package com.example.looma.feature.search.data.semantic

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import com.example.looma.feature.search.domain.SemanticChunk
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.Random
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class PassageVectorStoreMaintenanceTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("looma-vector-maintenance-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun skippedPathsReadsAllSkippedPathsInOneQueryAndIsolatesVaults() {
        val store = PassageVectorStore(File(tempDir, "skipped.db"))
        val vaultA = VaultId("vault-a")
        val vaultB = VaultId("vault-b")
        try {
            assertTrue(store.skippedPaths(vaultA).isEmpty())
            assertEquals(0, store.totalSkippedQueries)

            val expectedA = (0 until 50).map { NotePath("a/note_$it.md") }.toSet()
            val expectedB = (0 until 10).map { NotePath("b/note_$it.md") }.toSet()
            for (path in expectedA) {
                store.markSkipped(NoteId(vaultA, path), true)
            }
            for (path in expectedB) {
                store.markSkipped(NoteId(vaultB, path), true)
            }

            val beforeQueries = store.totalSkippedQueries
            val loadedA = store.skippedPaths(vaultA)
            assertEquals(beforeQueries + 1, store.totalSkippedQueries)
            assertEquals(expectedA, loadedA)
            assertEquals(expectedB, store.skippedPaths(vaultB))

            val cleared = NoteId(vaultA, NotePath("a/note_0.md"))
            store.markSkipped(cleared, false)
            assertFalse(store.isSkipped(cleared))
            assertEquals(expectedA - cleared.path, store.skippedPaths(vaultA))
        } finally {
            store.close()
        }
    }

    @Test
    fun pruneDeletesRetiredNotesInChunkedBatchesWithSinglePassCacheTombstoningAndMatchesExactScan() {
        val store = PassageVectorStore(File(tempDir, "prune-batched.db"))
        val vaultA = VaultId("vault-a")
        val vaultB = VaultId("vault-b")
        val random = Random(1234L)
        val dims = 64
        try {
            val totalNotesA = 1_000
            val passagesPerNote = 3
            val totalPassagesA = totalNotesA * passagesPerNote
            seedCorpus(store, vaultA, totalNotesA, passagesPerNote, dims, random)
            seedCorpus(store, vaultB, 10, 2, dims, random)

            val retiredSkippedOnly = (0 until 50).map { NoteId(vaultA, NotePath("skipped_only_%04d.md".format(it))) }
            store.inWriteTransaction { conn ->
                conn.prepare("INSERT OR IGNORE INTO skipped VALUES(?,?)").use { stmt ->
                    for (id in retiredSkippedOnly) {
                        stmt.reset()
                        stmt.bindText(1, vaultA.value)
                        stmt.bindText(2, id.path.relativePath)
                        stmt.step()
                    }
                }
            }

            val query = randomUnitVector(random, dims)
            store.rank(vaultId = vaultA, query = query, limit = 25)
            assertTrue(store.isCacheWarm(vaultA))

            val keepIds = (0 until 150).map { NoteId(vaultA, NotePath("note_%04d.md".format(it))) }.toSet()
            val retiredDocIds = (150 until totalNotesA).map { NoteId(vaultA, NotePath("note_%04d.md".format(it))) }.toSet()
            val txBefore = store.totalWriteTransactions

            store.prune(vaultA, keepIds)

            assertEquals(3, store.lastPruneWriteTransactions)
            assertEquals(txBefore + 3, store.totalWriteTransactions)
            assertEquals(totalPassagesA, store.lastPruneCacheScanPassages)
            assertTrue(store.isCacheWarm(vaultA))

            assertEquals(keepIds.map { it.path }.toSet(), store.fingerprints(vaultA).keys)
            assertTrue(store.skippedPaths(vaultA).isEmpty())
            assertEquals(10, store.fingerprints(vaultB).size)
            assertTrue(store.missing(vaultA, keepIds).isEmpty())
            assertEquals(retiredDocIds, store.missing(vaultA, retiredDocIds).toSet())

            val expected = store.rankExactScan(vaultId = vaultA, query = query, limit = 25)
            val actual = store.rank(vaultId = vaultA, query = query, limit = 25)
            assertEquals(25, expected.size)
            assertRankingsEqual(expected, actual)

            val txBeforeNoop = store.totalWriteTransactions
            store.prune(vaultA, keepIds)
            assertEquals(0, store.lastPruneWriteTransactions)
            assertEquals(txBeforeNoop, store.totalWriteTransactions)
            assertEquals(0, store.lastPruneCacheScanPassages)
        } finally {
            store.close()
        }
    }

    @Test
    fun pruneCooperativeCancellationBetweenChunksPreservesCacheConsistency() {
        val store = PassageVectorStore(File(tempDir, "prune-cancel.db"))
        val vault = VaultId("vault-cancel")
        val random = Random(5678L)
        val dims = 32
        try {
            seedCorpus(store, vault, noteCount = 900, passagesPerNote = 2, dims = dims, random = random)
            val query = randomUnitVector(random, dims)
            store.rank(vaultId = vault, query = query, limit = 20)
            assertTrue(store.isCacheWarm(vault))

            var checks = 0
            try {
                store.prune(vault, emptySet()) {
                    checks++
                    if (checks >= 6) throw CancellationException("cancelled mid-prune")
                }
                fail("Expected CancellationException during prune")
            } catch (_: CancellationException) {
            }

            assertEquals(1, store.lastPruneWriteTransactions)
            assertTrue(store.isCacheWarm(vault))
            assertEquals(500, store.fingerprints(vault).size)

            val expected = store.rankExactScan(vaultId = vault, query = query, limit = 20)
            val actual = store.rank(vaultId = vault, query = query, limit = 20)
            assertEquals(20, expected.size)
            assertRankingsEqual(expected, actual)
        } finally {
            store.close()
        }
    }

    @Test
    fun replaceOnWarmCacheQuantizesNewVectorsInMemoryAndReadsOnlyReusedKeysFromSqlite() = runBlocking {
        val store = PassageVectorStore(File(tempDir, "replace-warm.db"))
        val vault = VaultId("vault-replace")
        val random = Random(9012L)
        val dims = 64
        try {
            seedCorpus(store, vault, noteCount = 100, passagesPerNote = 2, dims = dims, random = random)
            val query = unitVector(0, dims)
            store.rank(vaultId = vault, query = query, limit = 10)
            assertTrue(store.isCacheWarm(vault))

            val noteId = NoteId(vault, NotePath("notes/live.md"))
            val initialChunks = listOf(
                SemanticChunk(0, 40, "S0"),
                SemanticChunk(50, 90, "S1"),
                SemanticChunk(100, 140, "S2"),
                SemanticChunk(150, 190, "S3"),
            )
            store.replace(
                id = noteId,
                revision = NoteRevision.Known("rev-1"),
                fingerprint = FileFingerprint(200L, 1_000L),
                chunks = initialChunks,
                key = { chunk ->
                    when (chunk.section) {
                        "S0", "S1" -> "key-shared"
                        "S2" -> "key-2"
                        else -> "key-3"
                    }
                },
                vector = { _, key ->
                    when (key) {
                        "key-shared" -> unitVector(0, dims)
                        "key-2" -> unitVector(1, dims)
                        else -> unitVector(2, dims)
                    }
                },
                dimensions = dims,
            )

            assertEquals(0, store.lastReplaceCacheBlobReads)
            assertTrue(store.isCacheWarm(vault))
            assertRankingsEqual(
                store.rankExactScan(vaultId = vault, query = unitVector(0, dims), limit = 10),
                store.rank(vaultId = vault, query = unitVector(0, dims), limit = 10),
            )
            assertRankingsEqual(
                store.rankExactScan(vaultId = vault, query = unitVector(2, dims), limit = 10),
                store.rank(vaultId = vault, query = unitVector(2, dims), limit = 10),
            )

            val updatedChunks = listOf(
                SemanticChunk(0, 40, "ReusedA"),
                SemanticChunk(50, 90, "ReusedB"),
                SemanticChunk(100, 140, "FreshA"),
                SemanticChunk(150, 190, "FreshB"),
            )
            var embedCalls = 0
            store.replace(
                id = noteId,
                revision = NoteRevision.Known("rev-2"),
                fingerprint = FileFingerprint(260L, 2_000L),
                chunks = updatedChunks,
                key = { chunk ->
                    when (chunk.section) {
                        "ReusedA" -> "key-shared"
                        "ReusedB" -> "key-2"
                        "FreshA" -> "key-fresh-a"
                        else -> "key-fresh-b"
                    }
                },
                vector = { _, key ->
                    embedCalls++
                    if (key == "key-fresh-a") unitVector(3, dims) else unitVector(4, dims)
                },
                dimensions = dims,
            )

            assertEquals(2, embedCalls)
            assertEquals(2, store.lastReplaceCacheBlobReads)
            assertTrue(store.isCacheWarm(vault))
            for (axis in listOf(0, 1, 3, 4)) {
                val axisQuery = unitVector(axis, dims)
                val exact = store.rankExactScan(vaultId = vault, query = axisQuery, limit = 10)
                val warm = store.rank(vaultId = vault, query = axisQuery, limit = 10)
                assertEquals(noteId, warm.first().id)
                assertRankingsEqual(exact, warm)
            }

            store.replace(
                id = noteId,
                revision = NoteRevision.Known("rev-3"),
                fingerprint = FileFingerprint(0L, 3_000L),
                chunks = emptyList(),
                key = { "" },
                vector = { _, _ -> unitVector(0, dims) },
                dimensions = dims,
            )
            assertEquals(0, store.lastReplaceCacheBlobReads)
            assertTrue(store.isCacheWarm(vault))
            assertTrue(store.missing(vault, setOf(noteId)).isEmpty())
            assertFalse(store.rank(vaultId = vault, query = unitVector(3, dims), limit = 10).any { it.id == noteId })

            store.replace(
                id = noteId,
                revision = NoteRevision.Known("rev-4"),
                fingerprint = FileFingerprint(50L, 4_000L),
                chunks = listOf(SemanticChunk(0, 10, "Mismatch")),
                key = { "key-mismatch" },
                vector = { _, _ -> unitVector(0, dims * 2) },
                dimensions = dims * 2,
            )
            assertFalse(store.isCacheWarm(vault))
        } finally {
            store.close()
        }
    }

    @Test
    fun benchmarkBatchedPruneAndSkippedPathsOutperformPerNoteLoops() {
        val noteCount = 600
        val passagesPerNote = 4
        val retiredCount = 500
        val dims = 64
        val vault = VaultId("vault-bench")
        val query = randomUnitVector(Random(77L), dims)

        val perNoteStore = PassageVectorStore(File(tempDir, "bench-per-note.db"))
        val batchedStore = PassageVectorStore(File(tempDir, "bench-batched.db"))
        try {
            seedCorpus(perNoteStore, vault, noteCount, passagesPerNote, dims, Random(42L))
            seedCorpus(batchedStore, vault, noteCount, passagesPerNote, dims, Random(42L))

            val allIds = (0 until noteCount).map { NoteId(vault, NotePath("note_%04d.md".format(it))) }
            val keepIds = allIds.take(noteCount - retiredCount).toSet()
            val retiredIds = allIds.drop(noteCount - retiredCount)

            val skippedBaselineBefore = perNoteStore.totalSkippedQueries
            val perNoteSkipStart = System.nanoTime()
            var perNoteSkippedHits = 0
            for (id in allIds) {
                if (perNoteStore.isSkipped(id)) perNoteSkippedHits++
            }
            val perNoteSkipMs = (System.nanoTime() - perNoteSkipStart) / 1_000_000.0
            val perNoteSkipQueries = perNoteStore.totalSkippedQueries - skippedBaselineBefore

            val skippedBatchedBefore = batchedStore.totalSkippedQueries
            val batchedSkipStart = System.nanoTime()
            val skippedSet = batchedStore.skippedPaths(vault)
            var batchedSkippedHits = 0
            for (id in allIds) {
                if (id.path in skippedSet) batchedSkippedHits++
            }
            val batchedSkipMs = (System.nanoTime() - batchedSkipStart) / 1_000_000.0
            val batchedSkipQueries = batchedStore.totalSkippedQueries - skippedBatchedBefore

            assertEquals(perNoteSkippedHits, batchedSkippedHits)
            assertEquals(noteCount, perNoteSkipQueries)
            assertEquals(1, batchedSkipQueries)
            assertTrue(
                "Expected batched skippedPaths (${"%.2f".format(batchedSkipMs)}ms) to be faster than per-note isSkipped (${"%.2f".format(perNoteSkipMs)}ms)",
                batchedSkipMs < perNoteSkipMs,
            )

            perNoteStore.rank(vaultId = vault, query = query, limit = 20)
            batchedStore.rank(vaultId = vault, query = query, limit = 20)
            assertTrue(perNoteStore.isCacheWarm(vault))
            assertTrue(batchedStore.isCacheWarm(vault))

            val perNoteTxBefore = perNoteStore.totalWriteTransactions
            val perNotePruneStart = System.nanoTime()
            for (id in retiredIds) {
                perNoteStore.remove(id)
            }
            val perNotePruneMs = (System.nanoTime() - perNotePruneStart) / 1_000_000.0
            val perNotePruneTx = perNoteStore.totalWriteTransactions - perNoteTxBefore

            val batchedTxBefore = batchedStore.totalWriteTransactions
            val batchedPruneStart = System.nanoTime()
            batchedStore.prune(vault, keepIds)
            val batchedPruneMs = (System.nanoTime() - batchedPruneStart) / 1_000_000.0
            val batchedPruneTx = batchedStore.totalWriteTransactions - batchedTxBefore

            println(
                "MAINTENANCE BENCHMARK ($noteCount notes, $retiredCount retired): " +
                    "skipped queries $perNoteSkipQueries -> $batchedSkipQueries (${"%.2f".format(perNoteSkipMs)}ms -> ${"%.2f".format(batchedSkipMs)}ms), " +
                    "prune tx $perNotePruneTx -> $batchedPruneTx (${"%.2f".format(perNotePruneMs)}ms -> ${"%.2f".format(batchedPruneMs)}ms), " +
                    "cache scan passages=${batchedStore.lastPruneCacheScanPassages}",
            )

            assertEquals(retiredCount, perNotePruneTx)
            assertEquals(2, batchedPruneTx)
            assertEquals(noteCount * passagesPerNote, batchedStore.lastPruneCacheScanPassages)
            assertTrue(
                "Expected batched prune (${"%.2f".format(batchedPruneMs)}ms) to be faster than per-note remove (${"%.2f".format(perNotePruneMs)}ms)",
                batchedPruneMs < perNotePruneMs,
            )

            val perNoteRanked = perNoteStore.rank(vaultId = vault, query = query, limit = 20)
            val batchedRanked = batchedStore.rank(vaultId = vault, query = query, limit = 20)
            assertRankingsEqual(perNoteRanked, batchedRanked)
            assertRankingsEqual(batchedStore.rankExactScan(vaultId = vault, query = query, limit = 20), batchedRanked)
        } finally {
            perNoteStore.close()
            batchedStore.close()
        }
    }

    private fun assertRankingsEqual(expected: List<RankedPassage>, actual: List<RankedPassage>) {
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("Rank id mismatch at $i", expected[i].id, actual[i].id)
            assertEquals("Rank anchor mismatch at $i", expected[i].anchor, actual[i].anchor)
            assertEquals("Rank section mismatch at $i", expected[i].section, actual[i].section)
            assertEquals(expected[i].score, actual[i].score, 1e-5)
        }
    }

    private fun seedCorpus(
        store: PassageVectorStore,
        vaultId: VaultId,
        noteCount: Int,
        passagesPerNote: Int,
        dims: Int,
        random: Random,
    ) {
        val buffer = ByteBuffer.allocate(dims * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        store.inWriteTransaction { conn ->
            conn.prepare("INSERT OR REPLACE INTO documents VALUES(?,?,?,?,?)").use { insertDoc ->
                conn.prepare("INSERT OR REPLACE INTO vectors VALUES(?,?,?,?)").use { insertVec ->
                    conn.prepare("INSERT OR REPLACE INTO passages VALUES(?,?,?,?,?,?)").use { insertPassage ->
                        for (n in 0 until noteCount) {
                            val path = "note_%04d.md".format(n)
                            insertDoc.reset()
                            insertDoc.bindText(1, vaultId.value)
                            insertDoc.bindText(2, path)
                            insertDoc.bindText(3, "rev-$n")
                            insertDoc.bindLong(4, 256L)
                            insertDoc.bindLong(5, 1_700_000_000_000L + n)
                            insertDoc.step()

                            for (p in 0 until passagesPerNote) {
                                val key = "k-$n-$p"
                                val vec = randomUnitVector(random, dims)
                                buffer.clear()
                                buffer.asFloatBuffer().put(vec)
                                val bytes = buffer.array().copyOf()

                                insertVec.reset()
                                insertVec.bindText(1, vaultId.value)
                                insertVec.bindText(2, path)
                                insertVec.bindText(3, key)
                                insertVec.bindBlob(4, bytes)
                                insertVec.step()

                                val start = p * 100
                                insertPassage.reset()
                                insertPassage.bindText(1, vaultId.value)
                                insertPassage.bindText(2, path)
                                insertPassage.bindLong(3, start.toLong())
                                insertPassage.bindLong(4, (start + 80).toLong())
                                insertPassage.bindText(5, "Section $p")
                                insertPassage.bindText(6, key)
                                insertPassage.step()
                            }
                        }
                    }
                }
            }
        }
        store.evictCache()
    }

    private fun randomUnitVector(random: Random, dims: Int): FloatArray {
        val v = FloatArray(dims)
        var sumSq = 0.0
        for (i in v.indices) {
            val g = random.nextGaussian().toFloat()
            v[i] = g
            sumSq += g.toDouble() * g.toDouble()
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm > 0f) {
            for (i in v.indices) v[i] /= norm
        }
        return v
    }

    private fun unitVector(hotIndex: Int, dims: Int): FloatArray = FloatArray(dims).also { arr ->
        arr[hotIndex] = 1f
    }
}

package com.example.looma.feature.search.data.semantic

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.localmodel.EmbeddingGemma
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PassageVectorStoreInt8IndexTest {
    private lateinit var context: Context
    private lateinit var tempDir: File
    private lateinit var store: PassageVectorStore
    private val vaultA = VaultId("vault-a")
    private val vaultB = VaultId("vault-b")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = Files.createTempDirectory("looma-int8-index-test").toFile()
        store = PassageVectorStore(context, File(tempDir, "passages.db"))
    }

    @After
    fun tearDown() {
        store.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun twoStageRankMatchesExactFloat32ScanOnTop20() {
        val random = Random(42L)
        val query = randomUnitVector(random)
        seedBulkCorpus(store, vaultA, noteCount = 300, passagesPerNote = 4, random = random)

        val expected = store.rankExactScan(vaultId = vaultA, query = query, limit = 20)
        val coldActual = store.rank(vaultId = vaultA, query = query, limit = 20)
        val warmActual = store.rank(vaultId = vaultA, query = query, limit = 20)

        assertEquals(20, expected.size)
        assertEquals(20, coldActual.size)
        assertEquals(20, warmActual.size)
        for (i in expected.indices) {
            assertEquals("Cold rank mismatch at $i", expected[i].id, coldActual[i].id)
            assertEquals("Cold anchor mismatch at $i", expected[i].anchor, coldActual[i].anchor)
            assertEquals("Cold section mismatch at $i", expected[i].section, coldActual[i].section)
            assertEquals(expected[i].score, coldActual[i].score, 1e-5)

            assertEquals("Warm rank mismatch at $i", expected[i].id, warmActual[i].id)
            assertEquals("Warm anchor mismatch at $i", expected[i].anchor, warmActual[i].anchor)
            assertEquals("Warm section mismatch at $i", expected[i].section, warmActual[i].section)
            assertEquals(expected[i].score, warmActual[i].score, 1e-5)
        }
    }

    @Test
    fun warmRankReadsOnlyBoundedCandidateBlobs() {
        val random = Random(99L)
        val noteCount = 400
        val passagesPerNote = 5
        val totalPassages = noteCount * passagesPerNote
        seedBulkCorpus(store, vaultA, noteCount = noteCount, passagesPerNote = passagesPerNote, random = random)

        val query1 = randomUnitVector(random)
        val query2 = randomUnitVector(random)

        store.rank(vaultId = vaultA, query = query1, limit = 20)
        assertTrue(store.isCacheWarm(vaultA))

        val warmResults = store.rank(vaultId = vaultA, query = query2, limit = 20)
        assertEquals(20, warmResults.size)
        assertTrue(
            "Expected at most 64 candidate notes, got ${store.lastRankCandidateNotes}",
            store.lastRankCandidateNotes <= 64,
        )
        assertTrue(
            "Expected bounded Stage 2 blob reads (<= ${64 * passagesPerNote}), got ${store.lastRankBlobReads} out of $totalPassages",
            store.lastRankBlobReads <= 64 * passagesPerNote,
        )
        assertTrue(
            "Expected warm blob reads (${store.lastRankBlobReads}) to be < 25% of full scan ($totalPassages)",
            store.lastRankBlobReads < totalPassages / 4,
        )
    }

    @Test
    fun benchmarkTwoThousandNotesTenThousandPassagesMeetsLatencyAndBlobReadTargets() {
        val random = Random(2026L)
        val noteCount = 2_000
        val passagesPerNote = 5
        val totalPassages = noteCount * passagesPerNote
        seedBulkCorpus(store, vaultA, noteCount = noteCount, passagesPerNote = passagesPerNote, random = random)

        val queries = List(7) { randomUnitVector(random) }

        repeat(2) {
            store.rankExactScan(vaultId = vaultA, query = queries[it], limit = 20)
        }
        var baselineBlobReads = 0
        val baselineSamplesMs = DoubleArray(queries.size)
        for (i in queries.indices) {
            val start = System.nanoTime()
            val hits = store.rankExactScan(vaultId = vaultA, query = queries[i], limit = 20)
            baselineSamplesMs[i] = (System.nanoTime() - start) / 1_000_000.0
            assertEquals(20, hits.size)
            baselineBlobReads = store.lastRankBlobReads
        }
        val baselineMedianMs = median(baselineSamplesMs)

        // Load int8 index cache (cold), then warm up the warm-cache JIT path before measuring.
        store.rank(vaultId = vaultA, query = queries[0], limit = 20)
        assertTrue(store.isCacheWarm(vaultA))
        repeat(3) {
            store.rank(vaultId = vaultA, query = queries[it % queries.size], limit = 20)
        }

        var warmBlobReads = 0
        val warmSamplesMs = DoubleArray(queries.size)
        for (i in queries.indices) {
            val start = System.nanoTime()
            val hits = store.rank(vaultId = vaultA, query = queries[i], limit = 20)
            warmSamplesMs[i] = (System.nanoTime() - start) / 1_000_000.0
            assertEquals(20, hits.size)
            warmBlobReads = store.lastRankBlobReads
        }
        val warmMedianMs = median(warmSamplesMs)

        val latencyDropPct = (1.0 - warmMedianMs / baselineMedianMs) * 100.0
        val blobDropPct = (1.0 - warmBlobReads.toDouble() / baselineBlobReads.toDouble()) * 100.0

        println(
            "BENCHMARK 2000 notes / $totalPassages passages (limit=20): " +
                "baseline=${"%.2f".format(baselineMedianMs)}ms ($baselineBlobReads blobs), " +
                "warm=${"%.2f".format(warmMedianMs)}ms ($warmBlobReads blobs), " +
                "latencyDrop=${"%.1f".format(latencyDropPct)}%, " +
                "blobDrop=${"%.1f".format(blobDropPct)}%",
        )

        assertEquals(totalPassages, baselineBlobReads)
        assertTrue(
            "Expected >= 95% SQLite blob read reduction, got ${"%.2f".format(blobDropPct)}% ($warmBlobReads / $baselineBlobReads)",
            blobDropPct >= 95.0,
        )
        assertTrue(
            "Expected >= 80% warm query latency reduction, got ${"%.2f".format(latencyDropPct)}% (warm=${"%.2f".format(warmMedianMs)}ms, baseline=${"%.2f".format(baselineMedianMs)}ms)",
            latencyDropPct >= 80.0,
        )
    }

    private fun median(samples: DoubleArray): Double {
        val sorted = samples.sortedArray()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    @Test
    fun lifecycleReplaceRemovePruneEvictAndCapFallbackStayConsistentWithSqlite() = runBlocking {
        val random = Random(7L)
        seedBulkCorpus(store, vaultA, noteCount = 80, passagesPerNote = 2, random = random)
        val query = unitVector(0)

        store.rank(vaultId = vaultA, query = query, limit = 10)
        assertTrue(store.isCacheWarm(vaultA))

        val addedId = NoteId(vaultA, NotePath("notes/added.md"))
        store.replace(
            id = addedId,
            revision = NoteRevision.Known("rev-added-1"),
            fingerprint = FileFingerprint(100L, 1_000L),
            chunks = listOf(SemanticChunk(0, 40, "Added")),
            key = { "k-added-1" },
            vector = { _, _ -> unitVector(0) },
        )
        assertEquals(addedId, store.rank(vaultId = vaultA, query = query, limit = 5).first().id)
        assertTrue(store.missing(vaultA, setOf(addedId)).isEmpty())

        store.replace(
            id = addedId,
            revision = NoteRevision.Known("rev-added-2"),
            fingerprint = FileFingerprint(120L, 2_000L),
            chunks = listOf(SemanticChunk(0, 50, "Updated")),
            key = { "k-added-2" },
            vector = { _, _ -> unitVector(1) },
        )
        val afterUpdate = store.rank(vaultId = vaultA, query = unitVector(1), limit = 5)
        assertEquals(addedId, afterUpdate.first().id)
        assertEquals("Updated", afterUpdate.first().section)
        assertEquals("rev-added-2", afterUpdate.first().anchor.revision)
        assertEquals(
            store.rankExactScan(vaultId = vaultA, query = query, limit = 10).map { it.id },
            store.rank(vaultId = vaultA, query = query, limit = 10).map { it.id },
        )

        store.remove(addedId)
        assertFalse(store.rank(vaultId = vaultA, query = unitVector(1), limit = 20).any { it.id == addedId })
        assertEquals(listOf(addedId), store.missing(vaultA, setOf(addedId)))

        val keepIds = (0 until 10).map { NoteId(vaultA, NotePath("note_%04d.md".format(it))) }.toSet()
        store.prune(vaultA, keepIds)
        val afterPrune = store.rank(vaultId = vaultA, query = query, limit = 20)
        assertEquals(10, afterPrune.size)
        assertTrue(afterPrune.all { it.id in keepIds })
        assertEquals(
            store.rankExactScan(vaultId = vaultA, query = query, limit = 20).map { it.id },
            afterPrune.map { it.id },
        )

        store.evictCache()
        assertFalse(store.isCacheWarm(vaultA))
        val afterReload = store.rank(vaultId = vaultA, query = query, limit = 20)
        assertTrue(store.isCacheWarm(vaultA))
        assertEquals(afterPrune, afterReload)

        val cappedStore = PassageVectorStore(context, File(tempDir, "capped.db"), maxCacheBytes = 1024L)
        try {
            seedBulkCorpus(cappedStore, vaultB, noteCount = 10, passagesPerNote = 2, random = random)
            val fallbackHits = cappedStore.rank(vaultId = vaultB, query = query, limit = 5)
            assertEquals(5, fallbackHits.size)
            assertFalse(cappedStore.isCacheWarm(vaultB))
            assertEquals(
                cappedStore.rankExactScan(vaultId = vaultB, query = query, limit = 5),
                fallbackHits,
            )
        } finally {
            cappedStore.close()
        }
    }

    private fun seedBulkCorpus(
        targetStore: PassageVectorStore,
        vaultId: VaultId,
        noteCount: Int,
        passagesPerNote: Int,
        random: Random,
    ) {
        val buffer = ByteBuffer.allocate(EmbeddingGemma.DIMENSIONS * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        targetStore.inWriteTransaction { conn ->
            conn.prepare("INSERT OR REPLACE INTO documents VALUES(?,?,?,?,?)").use { insertDoc ->
                conn.prepare("INSERT OR REPLACE INTO vectors VALUES(?,?,?,?)").use { insertVec ->
                    conn.prepare("INSERT OR REPLACE INTO passages VALUES(?,?,?,?,?,?)").use { insertPassage ->
                        for (n in 0 until noteCount) {
                            val path = "note_%04d.md".format(n)
                            insertDoc.reset()
                            insertDoc.bindText(1, vaultId.value)
                            insertDoc.bindText(2, path)
                            insertDoc.bindText(3, "rev-$n")
                            insertDoc.bindLong(4, 512L)
                            insertDoc.bindLong(5, 1_700_000_000_000L + n)
                            insertDoc.step()

                            for (p in 0 until passagesPerNote) {
                                val key = "k-$n-$p"
                                val vec = randomUnitVector(random)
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
        targetStore.evictCache()
    }

    private fun randomUnitVector(random: Random): FloatArray {
        val v = FloatArray(EmbeddingGemma.DIMENSIONS)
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

    private fun unitVector(index: Int): FloatArray = FloatArray(EmbeddingGemma.DIMENSIONS).apply {
        this[index] = 1f
    }
}

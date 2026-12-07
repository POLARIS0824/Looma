//package com.example.looma.feature.search.data.semantic
//
//import android.content.Context
//import androidx.test.core.app.ApplicationProvider
//import com.example.looma.core.model.NoteId
//import com.example.looma.core.model.NotePath
//import com.example.looma.core.model.NoteRevision
//import com.example.looma.core.model.VaultId
//import com.example.looma.core.note.FileFingerprint
//import com.example.looma.core.localmodel.EmbeddingGemma
//import java.io.File
//import java.nio.file.Files
//import kotlinx.coroutines.runBlocking
//import org.junit.After
//import org.junit.Assert.assertEquals
//import org.junit.Assert.assertFalse
//import org.junit.Assert.assertNotEquals
//import org.junit.Assert.assertTrue
//import org.junit.Before
//import org.junit.Test
//import org.junit.runner.RunWith
//import org.robolectric.RobolectricTestRunner
//import org.robolectric.annotation.Config
//
//@RunWith(RobolectricTestRunner::class)
//@Config(sdk = [29])
//class PassageVectorStoreTest {
//    private lateinit var tempDir: File
//    private lateinit var store: PassageVectorStore
//
//    private val vaultA = VaultId("vault-a")
//    private val vaultB = VaultId("vault-b")
//
//    @Before
//    fun setUp() {
//        val context = ApplicationProvider.getApplicationContext<Context>()
//        tempDir = Files.createTempDirectory("looma-vector-store-test").toFile()
//        store = PassageVectorStore(context, File(tempDir, "passages.db"))
//    }
//
//    @After
//    fun tearDown() {
//        store.close()
//        tempDir.deleteRecursively()
//    }
//
//    @Test
//    fun replaceWritesDocumentPassagesDeduplicatedVectorsAndFingerprints() = runBlocking {
//        val id = NoteId(vaultA, NotePath("notes/intro.md"))
//        val revision = NoteRevision.Known("rev-1")
//        val fingerprint = FileFingerprint(sizeBytes = 256L, modifiedAtMillis = 1_700_000_000_000L)
//        val chunks = listOf(
//            SemanticChunk(start = 0, end = 60, section = "Intro"),
//            SemanticChunk(start = 65, end = 125, section = "Duplicate"),
//            SemanticChunk(start = 130, end = 190, section = "Details"),
//        )
//        var embedCalls = 0
//
//        store.replace(
//            id = id,
//            revision = revision,
//            fingerprint = fingerprint,
//            chunks = chunks,
//            key = { chunk -> if (chunk.section == "Details") "key-details" else "key-shared" },
//            vector = { _, key ->
//                embedCalls++
//                if (key == "key-details") unitVector(1) else unitVector(0)
//            },
//        )
//
//        assertEquals(2, embedCalls)
//        assertEquals(mapOf(id.path to fingerprint), store.fingerprints(vaultA))
//        assertTrue(store.fingerprints(vaultB).isEmpty())
//
//        val hits = store.rank(vaultId = vaultA, query = unitVector(1))
//        assertEquals(1, hits.size)
//        val hit = hits.single()
//        assertEquals(id, hit.id)
//        assertEquals("rev-1", hit.anchor.revision)
//        assertEquals(130, hit.anchor.start)
//        assertEquals(190, hit.anchor.end)
//        assertEquals("Details", hit.section)
//        assertEquals(1.0, hit.score, 1e-4)
//    }
//
//    @Test
//    fun replaceExistingNoteReplacesPassagesAndUpdatesFingerprint() = runBlocking {
//        val id = NoteId(vaultA, NotePath("doc.md"))
//        val fp1 = FileFingerprint(sizeBytes = 100L, modifiedAtMillis = 1_000L)
//        val fp2 = FileFingerprint(sizeBytes = 220L, modifiedAtMillis = 2_000L)
//
//        store.replace(
//            id = id,
//            revision = NoteRevision.Known("rev-1"),
//            fingerprint = fp1,
//            chunks = listOf(SemanticChunk(start = 0, end = 80, section = "Old")),
//            key = { "key-old" },
//            vector = { _, _ -> unitVector(0) },
//        )
//
//        var secondEmbedCalls = 0
//        store.replace(
//            id = id,
//            revision = NoteRevision.Known("rev-2"),
//            fingerprint = fp2,
//            chunks = listOf(SemanticChunk(start = 10, end = 95, section = "New")),
//            key = { "key-new" },
//            vector = { _, _ ->
//                secondEmbedCalls++
//                unitVector(2)
//            },
//        )
//
//        assertEquals(1, secondEmbedCalls)
//        assertEquals(mapOf(id.path to fp2), store.fingerprints(vaultA))
//
//        val newQueryHits = store.rank(vaultId = vaultA, query = unitVector(2))
//        assertEquals(1, newQueryHits.size)
//        assertEquals("rev-2", newQueryHits.single().anchor.revision)
//        assertEquals("New", newQueryHits.single().section)
//        assertEquals(1.0, newQueryHits.single().score, 1e-4)
//
//        val oldQueryHits = store.rank(vaultId = vaultA, query = unitVector(0))
//        assertEquals(1, oldQueryHits.size)
//        assertEquals("New", oldQueryHits.single().section)
//        assertEquals(0.0, oldQueryHits.single().score, 1e-4)
//    }
//
//    @Test
//    fun rankComputesDotProductOrdersDescendingRespectsLimitIdsAndIsolatesVaults() = runBlocking {
//        val highId = NoteId(vaultA, NotePath("high.md"))
//        val midId = NoteId(vaultA, NotePath("mid.md"))
//        val lowId = NoteId(vaultA, NotePath("low.md"))
//        val otherVaultId = NoteId(vaultB, NotePath("other.md"))
//
//        replaceSingle(highId, "r-high", weightedVector(0 to 0.9f, 1 to 0.4358899f))
//        replaceSingle(midId, "r-mid", weightedVector(0 to 0.6f, 1 to 0.8f))
//        replaceSingle(lowId, "r-low", weightedVector(0 to 0.2f, 1 to 0.9797959f))
//        replaceSingle(otherVaultId, "r-other", unitVector(0))
//
//        val query = unitVector(0)
//        val all = store.rank(vaultId = vaultA, query = query)
//        assertEquals(listOf(highId, midId, lowId), all.map { it.id })
//        assertEquals(0.9, all[0].score, 1e-3)
//        assertEquals(0.6, all[1].score, 1e-3)
//        assertEquals(0.2, all[2].score, 1e-3)
//
//        val limited = store.rank(vaultId = vaultA, query = query, limit = 2)
//        assertEquals(listOf(highId, midId), limited.map { it.id })
//
//        val filtered = store.rank(
//            vaultId = vaultA,
//            query = query,
//            ids = listOf(midId, lowId, otherVaultId),
//        )
//        assertEquals(listOf(midId, lowId), filtered.map { it.id })
//
//        val vaultBHits = store.rank(vaultId = vaultB, query = query)
//        assertEquals(listOf(otherVaultId), vaultBHits.map { it.id })
//    }
//
//    @Test
//    fun rankRelatedExcludesSourceAndRanksByMultiVectorMaxSimilarity() = runBlocking {
//        val sourceId = NoteId(vaultA, NotePath("source.md"))
//        val strongMatchId = NoteId(vaultA, NotePath("strong.md"))
//        val weakMatchId = NoteId(vaultA, NotePath("weak.md"))
//        val unrelatedId = NoteId(vaultA, NotePath("unrelated.md"))
//
//        val q1 = unitVector(0)
//        val q2 = unitVector(1)
//        val centroid = normalizedVector(0 to 1f, 1 to 1f)
//
//        replaceSingle(sourceId, "r-src", q1)
//        store.replace(
//            id = strongMatchId,
//            revision = NoteRevision.Known("r-strong"),
//            fingerprint = FileFingerprint(200L, 10L),
//            chunks = listOf(
//                SemanticChunk(start = 0, end = 60, section = "Background"),
//                SemanticChunk(start = 70, end = 140, section = "Direct"),
//            ),
//            key = { it.section },
//            vector = { chunk, _ -> if (chunk.section == "Direct") q2 else unitVector(4) },
//        )
//        replaceSingle(weakMatchId, "r-weak", normalizedVector(0 to 0.5f, 3 to 0.8660254f))
//        replaceSingle(unrelatedId, "r-unrelated", unitVector(5))
//
//        val related = store.rankRelated(
//            vaultId = vaultA,
//            excludeId = sourceId,
//            queryCentroid = centroid,
//            queryChunks = listOf(q1, q2),
//            limit = 2,
//        )
//
//        assertFalse(related.any { it.id == sourceId })
//        assertEquals(listOf(strongMatchId, weakMatchId), related.map { it.id })
//        assertEquals("Direct", related.first().section)
//        assertTrue(related[0].score > related[1].score)
//    }
//
//    @Test
//    fun markDirtyAndClearDirtyRespectsTickets() {
//        val path1 = NotePath("a.md")
//        val path2 = NotePath("b.md")
//        val id1 = NoteId(vaultA, path1)
//        val id2 = NoteId(vaultA, path2)
//
//        assertTrue(store.dirty(vaultA).isEmpty())
//
//        store.mark(vaultA, listOf(path1, path2))
//        val initial = store.dirty(vaultA)
//        assertEquals(setOf(path1, path2), initial.keys)
//        val firstTicket1 = initial.getValue(path1)
//        val firstTicket2 = initial.getValue(path2)
//
//        store.mark(vaultA, listOf(path1), replaceTicket = true)
//        val rotatedTicket1 = store.dirty(vaultA).getValue(path1)
//        assertNotEquals(firstTicket1, rotatedTicket1)
//
//        store.clearDirty(id1, firstTicket1)
//        assertTrue(path1 in store.dirty(vaultA))
//
//        store.clearDirty(id1, rotatedTicket1)
//        assertFalse(path1 in store.dirty(vaultA))
//
//        store.mark(vaultA, listOf(path2), replaceTicket = false)
//        assertEquals(firstTicket2, store.dirty(vaultA).getValue(path2))
//
//        store.clearDirty(id2, firstTicket2)
//        assertTrue(store.dirty(vaultA).isEmpty())
//    }
//
//    @Test
//    fun lifecycleOfInitializedEnabledPartialSkippedRemoveAndClear() = runBlocking {
//        val id1 = NoteId(vaultA, NotePath("one.md"))
//        val id2 = NoteId(vaultA, NotePath("two.md"))
//        val idB = NoteId(vaultB, NotePath("other.md"))
//
//        assertFalse(store.initialized(vaultA))
//        assertFalse(store.enabled(vaultA))
//        assertFalse(store.isPartial(vaultA))
//
//        replaceSingle(id1, "r1", unitVector(0))
//        replaceSingle(idB, "rb", unitVector(0))
//
//        assertTrue(store.enabled(vaultA))
//        assertFalse(store.initialized(vaultA))
//
//        store.markInitialized(vaultA)
//        assertTrue(store.initialized(vaultA))
//        assertFalse(store.initialized(vaultB))
//
//        store.setPartial(vaultA, true)
//        assertTrue(store.isPartial(vaultA))
//        store.setPartial(vaultA, false)
//        assertFalse(store.isPartial(vaultA))
//
//        store.markSkipped(id2, true)
//        assertTrue(store.isPartial(vaultA))
//        store.markSkipped(id2, false)
//        assertFalse(store.isPartial(vaultA))
//
//        store.remove(id1)
//        assertTrue(store.fingerprints(vaultA).isEmpty())
//        assertTrue(store.rank(vaultId = vaultA, query = unitVector(0)).isEmpty())
//
//        replaceSingle(id1, "r1-again", unitVector(0))
//        store.mark(vaultA, listOf(id1.path))
//        store.setPartial(vaultA, true)
//        store.markSkipped(id2, true)
//
//        store.clear(vaultA)
//
//        assertFalse(store.initialized(vaultA))
//        assertFalse(store.enabled(vaultA))
//        assertFalse(store.isPartial(vaultA))
//        assertTrue(store.dirty(vaultA).isEmpty())
//        assertTrue(store.fingerprints(vaultA).isEmpty())
//        assertTrue(store.rank(vaultId = vaultA, query = unitVector(0)).isEmpty())
//
//        assertEquals(setOf(idB.path), store.fingerprints(vaultB).keys)
//        assertTrue(store.enabled(vaultB))
//    }
//
//    private suspend fun replaceSingle(id: NoteId, revision: String, vector: FloatArray) {
//        store.replace(
//            id = id,
//            revision = NoteRevision.Known(revision),
//            fingerprint = FileFingerprint(sizeBytes = 128L, modifiedAtMillis = 1_000L),
//            chunks = listOf(SemanticChunk(start = 0, end = 80, section = "Main")),
//            key = { revision },
//            vector = { _, _ -> vector },
//        )
//    }
//
//    private fun unitVector(index: Int): FloatArray = FloatArray(EmbeddingGemma.DIMENSIONS).apply {
//        this[index] = 1f
//    }
//
//    private fun weightedVector(vararg entries: Pair<Int, Float>): FloatArray =
//        FloatArray(EmbeddingGemma.DIMENSIONS).apply {
//            for ((index, value) in entries) this[index] = value
//        }
//
//    private fun normalizedVector(vararg entries: Pair<Int, Float>): FloatArray {
//        val raw = weightedVector(*entries)
//        var sumSq = 0.0
//        for (v in raw) sumSq += v.toDouble() * v.toDouble()
//        val norm = kotlin.math.sqrt(sumSq).toFloat()
//        if (norm > 0f) {
//            for (i in raw.indices) raw[i] /= norm
//        }
//        return raw
//    }
//}

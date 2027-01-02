package com.example.looma.feature.search.data

import android.app.Application
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.StableRead
import com.example.looma.core.note.fingerprint
import com.example.looma.core.note.isInside
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.search.domain.KeywordHit
import com.example.looma.feature.search.domain.SearchableNote
import com.example.looma.feature.search.domain.searchNote
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
class KeywordSearchBenchmarkTest {
    private lateinit var app: Application
    private lateinit var tempDir: File
    private lateinit var vaultDir: File
    private lateinit var scope: CoroutineScope
    private lateinit var vaults: VaultRepository
    private lateinit var vault: Vault
    private lateinit var ftsStore: KeywordFtsStore

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        tempDir = Files.createTempDirectory("looma-keyword-bench").toFile()
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-bench-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaults = VaultRepository(app, VaultStorageAccess(app), scope)
        runBlocking {
            assertNull(vaults.connect(vaultDir))
            vault = vaults.requireCurrentVault()
        }
        ftsStore = KeywordFtsStore(app, File(tempDir, "keyword-fts-bench.db"))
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
    fun benchmarkTwoThousandNotesUnboundedAndBoundedQueries() = runBlocking {
        val noteCount = 2_000
        val matchingIndices = setOf(150, 350, 550, 750, 950, 1_150, 1_350, 1_550, 1_750, 1_950)
        val query = "heliosphere_telemetry"
        val fillerBody = buildString {
            repeat(18) { line ->
                append("## Section ").append(line + 1).append('\n')
                append("- Local-first markdown knowledge bases benefit from incremental indexing and fast search.\n")
                append("Structured notes with **inline formatting** and `code_blocks` remain searchable offline.\n")
            }
        }

        val candidates = ArrayList<NoteEntry>(noteCount)
        for (i in 0 until noteCount) {
            val folder = "folder-${i % 20}"
            val relPath = "$folder/note-$i.md"
            val file = File(vaultDir, relPath)
            file.parentFile?.mkdirs()
            val extra = if (i in matchingIndices) {
                "\nTelemetry report containing $query metrics for probe $i.\n"
            } else {
                "\nStandard archive entry $i without target token.\n"
            }
            file.writeText(
                "---\ntags: [archive, bucket-${i % 10}]\n---\n# Note $i\n$fillerBody$extra",
            )
            candidates += NoteEntry(
                id = NoteId(vault.id, NotePath(relPath)),
                title = "Note $i",
                modifiedAt = Instant.ofEpochMilli(1_700_000_000_000L - i * 1_000L),
                tags = setOf("archive", "bucket-${i % 10}"),
                coverPath = null,
                markdownSnippet = "",
            )
        }

        val baselineFiles = CountingNoteFiles()
        val ftsFiles = CountingNoteFiles()
        val ftsSearcher = KeywordSearcher(vaults, ftsFiles, ftsStore = ftsStore)

        val coldHits = ftsSearcher.search(query, candidates)
        assertEquals(matchingIndices.size, coldHits.size)

        baselineFullVaultScan(vault, baselineFiles, candidates, query, Int.MAX_VALUE)
        ftsSearcher.search(query, candidates)

        val runs = 5
        val baselineUnboundedMs = DoubleArray(runs)
        var baselineUnboundedReads = 0
        for (r in 0 until runs) {
            baselineFiles.readStableCalls.set(0)
            val start = System.nanoTime()
            val hits = baselineFullVaultScan(vault, baselineFiles, candidates, query, Int.MAX_VALUE)
            baselineUnboundedMs[r] = (System.nanoTime() - start) / 1_000_000.0
            baselineUnboundedReads = baselineFiles.readStableCalls.get()
            assertEquals(matchingIndices.size, hits.size)
        }

        val postFixUnboundedMs = DoubleArray(runs)
        var postFixUnboundedReads = 0
        for (r in 0 until runs) {
            ftsFiles.readStableCalls.set(0)
            val start = System.nanoTime()
            val hits = ftsSearcher.search(query, candidates)
            postFixUnboundedMs[r] = (System.nanoTime() - start) / 1_000_000.0
            postFixUnboundedReads = ftsFiles.readStableCalls.get()
            assertEquals(matchingIndices.size, hits.size)
        }

        val baselineBoundedMs = DoubleArray(runs)
        var baselineBoundedReads = 0
        for (r in 0 until runs) {
            baselineFiles.readStableCalls.set(0)
            val start = System.nanoTime()
            val hits = baselineFullVaultScan(vault, baselineFiles, candidates, query, limit = 5)
            baselineBoundedMs[r] = (System.nanoTime() - start) / 1_000_000.0
            baselineBoundedReads = baselineFiles.readStableCalls.get()
            assertEquals(5, hits.size)
        }

        val postFixBoundedMs = DoubleArray(runs)
        var postFixBoundedReads = 0
        for (r in 0 until runs) {
            ftsFiles.readStableCalls.set(0)
            val start = System.nanoTime()
            val hits = ftsSearcher.search(query, candidates, limit = 5)
            postFixBoundedMs[r] = (System.nanoTime() - start) / 1_000_000.0
            postFixBoundedReads = ftsFiles.readStableCalls.get()
            assertEquals(5, hits.size)
        }

        val baseUnboundedMedian = median(baselineUnboundedMs)
        val postUnboundedMedian = median(postFixUnboundedMs)
        val unboundedDropPct = (1.0 - postUnboundedMedian / baseUnboundedMedian) * 100.0

        val baseBoundedMedian = median(baselineBoundedMs)
        val postBoundedMedian = median(postFixBoundedMs)
        val boundedDropPct = (1.0 - postBoundedMedian / baseBoundedMedian) * 100.0

        println(
            "BENCHMARK 2000 notes unbounded: " +
                "baseline=${"%.2f".format(baseUnboundedMedian)}ms ($baselineUnboundedReads reads), " +
                "postFix=${"%.2f".format(postUnboundedMedian)}ms ($postFixUnboundedReads reads), " +
                "latencyDrop=${"%.1f".format(unboundedDropPct)}%",
        )
        println(
            "BENCHMARK 2000 notes limit=5: " +
                "baseline=${"%.2f".format(baseBoundedMedian)}ms ($baselineBoundedReads reads), " +
                "postFix=${"%.2f".format(postBoundedMedian)}ms ($postFixBoundedReads reads), " +
                "latencyDrop=${"%.1f".format(boundedDropPct)}%",
        )

        assertEquals(noteCount, baselineUnboundedReads)
        assertTrue(
            "Expected at most ${matchingIndices.size} reads for unbounded query, got $postFixUnboundedReads",
            postFixUnboundedReads <= matchingIndices.size,
        )
        assertTrue(
            "Expected at most 5 reads for limit=5 query, got $postFixBoundedReads",
            postFixBoundedReads <= 5,
        )
        assertTrue(
            "Expected >= 80% unbounded median latency reduction, got ${"%.1f".format(unboundedDropPct)}% " +
                "(postFix=${"%.2f".format(postUnboundedMedian)}ms, baseline=${"%.2f".format(baseUnboundedMedian)}ms)",
            unboundedDropPct >= 80.0,
        )
        assertTrue(
            "Expected >= 80% bounded median latency reduction, got ${"%.1f".format(boundedDropPct)}% " +
                "(postFix=${"%.2f".format(postBoundedMedian)}ms, baseline=${"%.2f".format(baseBoundedMedian)}ms)",
            boundedDropPct >= 80.0,
        )
    }

    @Test
    fun benchmarkTwoThousandNotesInteractiveWarmQueriesUnboundedAndLimit50() = runBlocking {
        val noteCount = 2_000
        val matchingIndices = setOf(150, 350, 550, 750, 950, 1_150, 1_350, 1_550, 1_750, 1_950)
        val query = "heliosphere_telemetry"
        val fillerBody = buildString {
            repeat(18) { line ->
                append("## Section ").append(line + 1).append('\n')
                append("- Local-first markdown knowledge bases benefit from incremental indexing and fast search.\n")
                append("Structured notes with **inline formatting** and `code_blocks` remain searchable offline.\n")
            }
        }

        val candidates = ArrayList<NoteEntry>(noteCount)
        for (i in 0 until noteCount) {
            val folder = "folder-${i % 20}"
            val relPath = "$folder/note-$i.md"
            val file = File(vaultDir, relPath)
            file.parentFile?.mkdirs()
            val extra = if (i in matchingIndices) {
                "\nTelemetry report containing $query metrics for probe $i.\n"
            } else {
                "\nStandard archive entry $i without target token.\n"
            }
            file.writeText(
                "---\ntags: [archive, bucket-${i % 10}]\n---\n# Note $i\n$fillerBody$extra",
            )
            candidates += NoteEntry(
                id = NoteId(vault.id, NotePath(relPath)),
                title = "Note $i",
                modifiedAt = Instant.ofEpochMilli(1_700_000_000_000L - i * 1_000L),
                tags = setOf("archive", "bucket-${i % 10}"),
                coverPath = null,
                markdownSnippet = "",
            )
        }

        val ftsFiles = CountingNoteFiles()
        val ftsSearcher = KeywordSearcher(vaults, ftsFiles, ftsStore = ftsStore)
        ftsSearcher.reconcile(candidates)
        ftsSearcher.search(query, candidates, reconcileMode = KeywordReconcileMode.ALWAYS)
        ftsSearcher.search(query, candidates, reconcileMode = KeywordReconcileMode.IF_UNRECONCILED)

        val runs = 7
        val alwaysUnboundedMs = DoubleArray(runs)
        val interactiveUnboundedMs = DoubleArray(runs)
        var interactiveUnboundedReads = 0
        for (r in 0 until runs) {
            val startAlways = System.nanoTime()
            val alwaysHits = ftsSearcher.search(query, candidates, reconcileMode = KeywordReconcileMode.ALWAYS)
            alwaysUnboundedMs[r] = (System.nanoTime() - startAlways) / 1_000_000.0
            assertEquals(matchingIndices.size, alwaysHits.size)

            ftsFiles.readStableCalls.set(0)
            val startInteractive = System.nanoTime()
            val interactiveHits = ftsSearcher.search(query, candidates, reconcileMode = KeywordReconcileMode.IF_UNRECONCILED)
            interactiveUnboundedMs[r] = (System.nanoTime() - startInteractive) / 1_000_000.0
            interactiveUnboundedReads = ftsFiles.readStableCalls.get()
            assertEquals(matchingIndices.size, interactiveHits.size)
        }

        val alwaysLimit50Ms = DoubleArray(runs)
        val interactiveLimit50Ms = DoubleArray(runs)
        var interactiveLimit50Reads = 0
        for (r in 0 until runs) {
            val startAlways = System.nanoTime()
            val alwaysHits = ftsSearcher.search(query, candidates, limit = 50, reconcileMode = KeywordReconcileMode.ALWAYS)
            alwaysLimit50Ms[r] = (System.nanoTime() - startAlways) / 1_000_000.0
            assertEquals(matchingIndices.size, alwaysHits.size)

            ftsFiles.readStableCalls.set(0)
            val startInteractive = System.nanoTime()
            val interactiveHits = ftsSearcher.search(query, candidates, limit = 50, reconcileMode = KeywordReconcileMode.IF_UNRECONCILED)
            interactiveLimit50Ms[r] = (System.nanoTime() - startInteractive) / 1_000_000.0
            interactiveLimit50Reads = ftsFiles.readStableCalls.get()
            assertEquals(matchingIndices.size, interactiveHits.size)
        }

        val alwaysUnboundedMedian = median(alwaysUnboundedMs)
        val interactiveUnboundedMedian = median(interactiveUnboundedMs)
        val alwaysLimit50Median = median(alwaysLimit50Ms)
        val interactiveLimit50Median = median(interactiveLimit50Ms)

        println(
            "BENCHMARK interactive 2000 notes unbounded: " +
                "alwaysReconcile=${"%.2f".format(alwaysUnboundedMedian)}ms, " +
                "interactiveWarm=${"%.2f".format(interactiveUnboundedMedian)}ms ($interactiveUnboundedReads reads)",
        )
        println(
            "BENCHMARK interactive 2000 notes limit=50: " +
                "alwaysReconcile=${"%.2f".format(alwaysLimit50Median)}ms, " +
                "interactiveWarm=${"%.2f".format(interactiveLimit50Median)}ms ($interactiveLimit50Reads reads)",
        )

        assertTrue(interactiveUnboundedReads <= matchingIndices.size)
        assertTrue(interactiveLimit50Reads <= matchingIndices.size)
        assertTrue(
            "Expected interactive warm unbounded latency (${"%.2f".format(interactiveUnboundedMedian)}ms) " +
                "to be lower than always-reconcile (${"%.2f".format(alwaysUnboundedMedian)}ms)",
            interactiveUnboundedMedian < alwaysUnboundedMedian,
        )
        assertTrue(
            "Expected interactive warm limit=50 latency (${"%.2f".format(interactiveLimit50Median)}ms) " +
                "to be lower than always-reconcile (${"%.2f".format(alwaysLimit50Median)}ms)",
            interactiveLimit50Median < alwaysLimit50Median,
        )
    }

    private suspend fun baselineFullVaultScan(
        vault: Vault,
        files: NoteFiles,
        candidates: List<NoteEntry>,
        keyword: String,
        limit: Int,
    ): List<KeywordHit> {
        val rootDir = withContext(Dispatchers.IO) { File(vault.rootPath).canonicalFile }
        val cursor = AtomicInteger()
        val hits = arrayOfNulls<KeywordHit>(candidates.size)
        coroutineScope {
            repeat(4) {
                launch(Dispatchers.IO) {
                    while (true) {
                        ensureActive()
                        val index = cursor.getAndIncrement()
                        if (index >= candidates.size) break
                        val entry = candidates[index]
                        val file = File(rootDir, entry.id.path.relativePath)
                        if (!file.isInside(rootDir)) continue
                        val target = SearchableNote(entry.id, entry.title, entry.tags)
                        hits[index] = when (val read = files.readStable(vault, entry.id.path, file.fingerprint())) {
                            is StableRead.Read -> searchNote(target, read.text, keyword)
                            StableRead.Missing -> null
                            StableRead.Changed, StableRead.Unreadable -> searchNote(target, "", keyword)
                        }
                    }
                }
            }
        }
        return hits.asSequence().filterNotNull().take(limit).toList()
    }

    private fun median(values: DoubleArray): Double {
        val sorted = values.sortedArray()
        return sorted[sorted.size / 2]
    }

    private class CountingNoteFiles : NoteFiles() {
        val readStableCalls = AtomicInteger(0)

        override suspend fun readStable(rootDir: File, path: NotePath, expected: FileFingerprint): StableRead {
            readStableCalls.incrementAndGet()
            return super.readStable(rootDir, path, expected)
        }
    }
}

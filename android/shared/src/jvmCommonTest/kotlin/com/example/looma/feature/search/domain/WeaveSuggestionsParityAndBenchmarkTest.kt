package com.example.looma.feature.search.domain

import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.IndexDelta
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.IndexedListingNote
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.markdown.frontmatterEnd
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.Backlink
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.model.wiki.WikiNote
import com.example.looma.core.model.wiki.wikiPathOf
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.LinkHint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.search.data.semantic.SemanticSearchPort
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeaveSuggestionsParityAndBenchmarkTest {
    private val vaultId = VaultId("vault-weave")
    private val vault = Vault(vaultId, "/tmp/looma-weave-test")
    private val sourceId = NoteId(vaultId, NotePath("Active.md"))

    @Test
    fun scoringParityAcrossAsciiUnicodeHanOverlappingAndTailMatches() = runBlocking {
        val entries = listOf(
            entry("Active.md", "Active", tags = setOf("architecture", "sync"), snippet = "Source note"),
            entry("ascii-title.md", "Distributed Cache", tags = setOf("architecture"), snippet = "Cache invalidation notes"),
            entry("dup-a/design.md", "Design", tags = emptySet(), snippet = "UI patterns"),
            entry("dup-b/design.md", "design", tags = emptySet(), snippet = "System architecture"),
            entry("overlap-short.md", "Graph", tags = emptySet(), snippet = "Short title"),
            entry("overlap-long.md", "Knowledge Graph", tags = emptySet(), snippet = "Longer overlapping title"),
            entry("overlap-engine.md", "Graph Engine", tags = emptySet(), snippet = "Overlapping suffix/prefix"),
            entry("unicode-latin.md", "Café Résumé", tags = emptySet(), snippet = "European notes"),
            entry("unicode-cyrillic.md", "Архитектура", tags = emptySet(), snippet = "Система"),
            entry("unicode-greek.md", "Αλγόριθμος", tags = emptySet(), snippet = "Μαθηματικά"),
            entry("han-full.md", "知识图谱", tags = emptySet(), snippet = "本地优先笔记系统"),
            entry("han-sub.md", "图谱", tags = emptySet(), snippet = "双向链接与检索"),
            entry("han-bigram.md", "索引优化", tags = emptySet(), snippet = "增量同步和本地检索策略"),
            entry("keywords-only.md", "Unrelated Title", tags = emptySet(), snippet = "Telemetry pipeline with Distributed heuristics and Graph"),
            entry("blank-title.md", "   ", tags = setOf("sync"), snippet = "Blank title with shared tag"),
            entry("semantic-only.md", "Completely Orthogonal", tags = emptySet(), snippet = "No lexical overlap"),
            entry("already-linked.md", "Linked Target", tags = setOf("architecture"), snippet = "Referenced via wikilink"),
            entry("backlink-target.md", "Backlink Source", tags = setOf("sync"), snippet = "Links back to active"),
            entry("tail-note.md", "EndOfDocumentMarker", tags = emptySet(), snippet = "Only matched at the end"),
        )

        val filler = "Standard prose paragraph about distributed telemetry pipeline and incremental sync.\n".repeat(16_000)
        val sourceContent = buildString {
            append("---\ntags: [architecture, sync]\n---\n")
            append("# Active Note\n")
            append("Discussing DISTRIBUTED CACHE, DESIGN, Knowledge Graph Engine, ")
            append("café résumé, архитектура, αλγόριθμος, 知识图谱, 增量同步, ")
            append("and [[already-linked]].\n")
            append(filler)
            append("\nFinal tail mention: endofdocumentmarker.\n")
        }
        assertTrue("Body should exceed 1 MiB to verify full-body coverage", sourceContent.length > 1_000_000)

        val semanticHits = listOf(
            SemanticResult(
                id = NoteId(vaultId, NotePath("semantic-only.md")),
                anchor = PassageAnchor("rev1", 0, 12),
                section = "Overview",
                excerpt = "Semantic match excerpt",
                similarity = 0.87,
            ),
            SemanticResult(
                id = NoteId(vaultId, NotePath("ascii-title.md")),
                anchor = PassageAnchor("rev2", 5, 25),
                section = "Caching",
                excerpt = "Hybrid semantic excerpt",
                similarity = 0.72,
            ),
        )

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val backlinkTarget = NoteId(vaultId, NotePath("backlink-target.md"))
            val store = InMemoryIndexStore(
                vault = vault,
                initialEntries = entries,
                backlinksForSource = mapOf(sourceId to listOf(Backlink(backlinkTarget, "Backlink Source"))),
            )
            val noteIndex = createNoteIndex(vault, store, scope)
            val semantic = StubSemanticPort(hits = semanticHits)

            val actual = computeWeaveSuggestions(sourceId, sourceContent, semantic, noteIndex)
            val expected = baselineComputeWeaveSuggestions(
                sourceId = sourceId,
                sourceContent = sourceContent,
                entries = entries,
                wiki = store.wikiContext(sourceId),
                semanticHits = semanticHits,
                semanticStatus = WeaveSemanticStatus.Ready,
            )

            assertEquals(expected.semanticStatus, actual.semanticStatus)
            assertEquals(expected.candidatePaths, actual.candidatePaths)
            assertEquals(expected.scored, actual.scored)
            assertEquals(
                expected.filterAndRank(emptySet(), emptySet(), excludeLinked = true),
                actual.filterAndRank(emptySet(), emptySet(), excludeLinked = true),
            )
            assertEquals(
                expected.filterAndRank(emptySet(), emptySet(), excludeLinked = false),
                actual.filterAndRank(emptySet(), emptySet(), excludeLinked = false),
            )

            val byPath = actual.scored.associateBy { it.suggestion.targetId.path.relativePath }
            assertTrue(byPath.getValue("tail-note.md").suggestion.matchedTitle)
            assertTrue(byPath.getValue("han-full.md").suggestion.matchedTitle)
            assertTrue(byPath.getValue("han-sub.md").suggestion.matchedTitle)
            assertTrue(byPath.getValue("unicode-latin.md").suggestion.matchedTitle)
            assertTrue(byPath.getValue("unicode-cyrillic.md").suggestion.matchedTitle)
            assertTrue(byPath.getValue("unicode-greek.md").suggestion.matchedTitle)
            assertTrue(byPath.getValue("dup-a/design.md").suggestion.matchedTitle)
            assertTrue(byPath.getValue("dup-b/design.md").suggestion.matchedTitle)
            assertEquals(WeaveMatchSource.Hybrid, byPath.getValue("ascii-title.md").suggestion.matchSource)
            assertEquals(WeaveMatchSource.Semantic, byPath.getValue("semantic-only.md").suggestion.matchSource)
            assertEquals(WeaveMatchSource.Lexical, byPath.getValue("han-full.md").suggestion.matchSource)
            assertTrue(byPath.getValue("already-linked.md").suggestion.alreadyLinked)
            assertTrue(byPath.getValue("backlink-target.md").suggestion.alreadyLinked)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun benchmarkTwoThousandNotesHalfMegabyteBodyVerifiesLinearScaling() = runBlocking {
        val bodyTargetBytes = 512 * 1024
        val sourceContent = buildSyntheticBody(bodyTargetBytes)
        val entries2000 = buildSyntheticVault(2_000)
        val entries500 = entries2000.take(501) // source + 500 candidates

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val store2000 = InMemoryIndexStore(vault, entries2000)
            val index2000 = createNoteIndex(vault, store2000, scope)
            val store500 = InMemoryIndexStore(vault, entries500)
            val index500 = createNoteIndex(vault, store500, scope)
            val semantic = StubSemanticPort(supported = false, hits = emptyList())

            // Warmup optimized paths
            val actual2000 = computeWeaveSuggestions(sourceId, sourceContent, semantic, index2000)
            computeWeaveSuggestions(sourceId, sourceContent, semantic, index500)

            // Measure baseline O(N * |body|) once and verify exact parity on the 2,000-note vault
            val baseStart = System.nanoTime()
            val expected2000 = baselineComputeWeaveSuggestions(
                sourceId = sourceId,
                sourceContent = sourceContent,
                entries = entries2000,
                wiki = store2000.wikiContext(sourceId),
                semanticHits = emptyList(),
                semanticStatus = WeaveSemanticStatus.Unavailable,
            )
            val baseMedian = (System.nanoTime() - baseStart) / 1_000_000.0
            assertEquals(expected2000.scored, actual2000.scored)

            val runs = 3
            val optimized2000Ms = DoubleArray(runs)
            val optimized500Ms = DoubleArray(runs)

            for (r in 0 until runs) {
                val t1 = System.nanoTime()
                val opt2000 = computeWeaveSuggestions(sourceId, sourceContent, semantic, index2000)
                optimized2000Ms[r] = (System.nanoTime() - t1) / 1_000_000.0
                assertEquals(expected2000.scored.size, opt2000.scored.size)

                val t2 = System.nanoTime()
                computeWeaveSuggestions(sourceId, sourceContent, semantic, index500)
                optimized500Ms[r] = (System.nanoTime() - t2) / 1_000_000.0
            }

            val opt2000Median = median(optimized2000Ms)
            val opt500Median = median(optimized500Ms)
            val speedup = baseMedian / opt2000Median.coerceAtLeast(0.001)
            val scalingRatio = opt2000Median / opt500Median.coerceAtLeast(0.001)

            println(
                "WEAVE BENCHMARK (2000 notes x 512 KiB body): " +
                    "baseline=${"%.2f".format(baseMedian)}ms, " +
                    "optimized2000=${"%.2f".format(opt2000Median)}ms, " +
                    "optimized500=${"%.2f".format(opt500Median)}ms, " +
                    "speedup=${"%.1f".format(speedup)}x, " +
                    "ratio(2000/500)=${"%.2f".format(scalingRatio)}x",
            )

            assertTrue(
                "Expected Aho-Corasick + lazy filtering to be at least 3x faster than O(N * |body|) baseline, " +
                    "got ${"%.2f".format(speedup)}x (baseline=${"%.2f".format(baseMedian)}ms, optimized=${"%.2f".format(opt2000Median)}ms)",
                speedup >= 3.0,
            )
            assertTrue(
                "Expected O(|body| + sum(|title|)) scaling from 500 to 2000 notes (ratio < 3.0x), " +
                    "got ${"%.2f".format(scalingRatio)}x (500=${"%.2f".format(opt500Median)}ms, 2000=${"%.2f".format(opt2000Median)}ms)",
                scalingRatio < 3.0,
            )
        } finally {
            scope.cancel()
        }
    }

    private fun buildSyntheticBody(targetBytes: Int): String = buildString(targetBytes + 256) {
        append("---\ntags: [bench, kmp]\n---\n")
        append("# Active Benchmark Note\n")
        append("Opening reference to Synthetic Title 42 and 知识笔记 100 and Café Note 7.\n")
        val chunk = "Local-first markdown editing with incremental indexing, coroutine scheduling, and deterministic wiki link resolution across desktop and mobile vaults.\n"
        while (length < targetBytes - 128) {
            append(chunk)
        }
        append("\nTail reference to Synthetic Title 1995 and Café Note 1800.\n")
    }

    private fun buildSyntheticVault(candidateCount: Int): List<NoteEntry> {
        val list = ArrayList<NoteEntry>(candidateCount + 1)
        list += entry("Active.md", "Active Benchmark Note", tags = setOf("bench", "kmp"), snippet = "Active note")
        for (i in 0 until candidateCount) {
            val title = when {
                i % 100 == 0 -> "知识笔记 $i"
                i % 200 == 7 || i == 1800 -> "Café Note $i"
                else -> "Synthetic Title $i"
            }
            val snippet = if (i % 50 == 0) {
                "Incremental indexing and deterministic wiki link resolution entry $i"
            } else {
                "Archive record number $i with unrelated metadata"
            }
            list += entry(
                path = "folder-${i % 20}/note-$i.md",
                title = title,
                tags = if (i % 250 == 0) setOf("kmp") else setOf("archive-${i % 10}"),
                snippet = snippet,
            )
        }
        return list
    }

    private fun baselineComputeWeaveSuggestions(
        sourceId: NoteId,
        sourceContent: String,
        entries: List<NoteEntry>,
        wiki: WikiContext,
        semanticHits: List<SemanticResult>,
        semanticStatus: WeaveSemanticStatus,
    ): WeaveSuggestionPool {
        val sourceEntry = entries.firstOrNull { it.id == sourceId }
        val candidates = entries.filter { it.id != sourceId }
        val linkedTargets = linkedIdsOf(sourceContent, wiki)
        val bodyStart = frontmatterEnd(sourceContent)
        val bodyText = if (bodyStart in 0..sourceContent.length) sourceContent.substring(bodyStart) else sourceContent
        val semanticById = semanticHits.associateBy { it.id }
        val sourceTerms = extractTerms(bodyText)
        val sourceTags = sourceEntry?.tags.orEmpty()
        val candidatePaths = candidates.mapTo(HashSet(candidates.size)) { it.id.path }

        val scored = mutableListOf<ScoredWeaveSuggestion>()
        for (entry in candidates) {
            val alreadyLinked = entry.id in linkedTargets
            val sem = semanticById[entry.id]
            val sharedTags = if (sourceTags.isNotEmpty()) entry.tags.intersect(sourceTags) else emptySet()
            val titleMatched = entry.title.isNotBlank() && bodyText.contains(entry.title, ignoreCase = true)
            val matchedKeywords = sourceTerms.filter { term ->
                entry.title.contains(term, ignoreCase = true) ||
                    entry.markdownSnippet.contains(term, ignoreCase = true)
            }.take(3)
            val lexicalScore = sharedTags.size * 2.0 +
                (if (titleMatched) 3.0 else 0.0) +
                matchedKeywords.size * 1.2
            val hasLexical = sharedTags.isNotEmpty() || titleMatched || matchedKeywords.size >= 2
            if (sem == null && !hasLexical) continue

            val source = when {
                sem != null && hasLexical -> WeaveMatchSource.Hybrid
                sem != null -> WeaveMatchSource.Semantic
                else -> WeaveMatchSource.Lexical
            }
            val score = (sem?.similarity ?: 0.0) * 10.0 + lexicalScore
            scored += ScoredWeaveSuggestion(
                score = score,
                suggestion = WeaveSuggestion(
                    targetId = entry.id,
                    title = entry.title,
                    reference = wikiPathOf(entry.id.path),
                    excerpt = sem?.excerpt ?: entry.markdownSnippet,
                    section = sem?.section.orEmpty(),
                    anchor = sem?.anchor,
                    similarity = sem?.similarity,
                    tags = sharedTags,
                    keywords = matchedKeywords,
                    matchedTitle = titleMatched,
                    matchSource = source,
                    alreadyLinked = alreadyLinked,
                ),
            )
        }
        return WeaveSuggestionPool(scored, candidatePaths, semanticStatus)
    }

    private fun entry(
        path: String,
        title: String,
        tags: Set<String>,
        snippet: String,
    ): NoteEntry = NoteEntry(
        id = NoteId(vaultId, NotePath(path)),
        title = title,
        modifiedAt = Instant.ofEpochSecond(1_700_000_000L),
        tags = tags,
        coverPath = null,
        markdownSnippet = snippet,
    )

    private fun median(values: DoubleArray): Double {
        val sorted = values.sortedArray()
        return sorted[sorted.size / 2]
    }

    private fun createNoteIndex(
        vault: Vault,
        store: IndexStorePort,
        scope: CoroutineScope,
    ): NoteIndex {
        val vaults = object : VaultProvider {
            override suspend fun requireCurrentVault(): Vault = vault
        }
        return NoteIndex(
            store = store,
            files = NoteFiles(),
            vaults = vaults,
            notes = NoteStore(vaults, store),
            scope = scope,
        )
    }

    private class StubSemanticPort(
        override val supported: Boolean = true,
        private val hits: List<SemanticResult>,
    ) : SemanticSearchPort {
        override val modelState: Flow<SemanticWorkState> = MutableStateFlow(SemanticWorkState.Ready)
        override val indexState: Flow<SemanticWorkState> = MutableStateFlow(SemanticWorkState.Ready)
        override val hasIndex: Flow<Boolean> = MutableStateFlow(true)

        override suspend fun search(
            query: String,
            candidates: List<NoteEntry>,
            limit: Int,
        ): List<SemanticResult> = hits.take(limit)

        override suspend fun releaseModel() = Unit
    }

    private class InMemoryIndexStore(
        private val vault: Vault,
        initialEntries: List<NoteEntry>,
        private val backlinksForSource: Map<NoteId, List<Backlink>> = emptyMap(),
    ) : IndexStorePort {
        private val _changes = MutableSharedFlow<IndexChange>(extraBufferCapacity = 8)
        override val changes: SharedFlow<IndexChange> = _changes
        private val entries = initialEntries.toMutableList()
        private var currentVersion = 1L

        override suspend fun loadListing(vaultId: VaultId): List<IndexedListingNote> =
            entries.map { IndexedListingNote(it, FileFingerprint(100L, 1_700_000_000_000L)) }

        override suspend fun version(vaultId: VaultId): Long = currentVersion

        override suspend fun applyIfVersion(vault: Vault, delta: IndexDelta, expectedVersion: Long): Boolean = true

        override suspend fun wikiContext(id: NoteId): WikiContext {
            val linksByNote = buildMap<NoteId, List<String>> {
                for ((target, backlinks) in backlinksForSource) {
                    val targetName = this@InMemoryIndexStore.entries
                        .firstOrNull { it.id == target }
                        ?.id?.path?.relativePath?.removeSuffix(".md")
                        ?: continue
                    for (bl in backlinks) {
                        put(bl.id, getOrDefault(bl.id, emptyList()) + targetName)
                    }
                }
            }
            val graph = WikiGraph(
                notes = entries.map { WikiNote(it.id, it.title) },
                linksByNote = linksByNote,
            )
            return graph.context(id)
        }

        override suspend fun apply(change: NoteChange) = Unit

        override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
    }
}

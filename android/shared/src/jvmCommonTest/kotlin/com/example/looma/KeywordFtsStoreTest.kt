package com.example.looma

import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.search.data.IndexedKeywordDocument
import com.example.looma.feature.search.data.KeywordFtsStore
import com.example.looma.feature.search.data.KeywordReconcileMode
import com.example.looma.feature.search.data.KeywordSearcher
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeywordFtsStoreTest {
    @Test
    fun indexesQueriesUpdatesDeletesAndPersistsAcrossReopen() {
        val dir = Files.createTempDirectory("looma-fts-test").toFile()
        val dbFile = File(dir, "keyword-fts.db")
        val vaultId = VaultId("v1")
        val pathA = NotePath("notes/alpha.md")
        val pathB = NotePath("notes/beta.md")
        val fp1 = FileFingerprint(sizeBytes = 100L, modifiedAtMillis = 1_000L)
        val fp2 = FileFingerprint(sizeBytes = 120L, modifiedAtMillis = 2_000L)

        try {
            KeywordFtsStore(dbFile).use { store ->
                val docA = IndexedKeywordDocument(
                    path = pathA,
                    fingerprint = fp1,
                    metaHash = KeywordFtsStore.computeMetaHash("Kotlin Multiplatform", setOf("kmp", "architecture")),
                    tokens = KeywordFtsStore.buildDocumentTokens(
                        title = "Kotlin Multiplatform",
                        tags = setOf("kmp", "architecture"),
                        rawText = "# Kotlin Multiplatform\n\nSharing **data layers** across Android and Desktop 笔记检索.",
                    ),
                )
                val docB = IndexedKeywordDocument(
                    path = pathB,
                    fingerprint = fp1,
                    metaHash = KeywordFtsStore.computeMetaHash("Daily Journal", setOf("journal")),
                    tokens = KeywordFtsStore.buildDocumentTokens(
                        title = "Daily Journal",
                        tags = setOf("journal"),
                        rawText = "Bought coffee and read about SQLite WAL mode.",
                    ),
                )
                store.applyBatch(vaultId, upserts = listOf(docA, docB), removed = emptyList())

                val asciiHits = store.queryCandidatePaths(vaultId, "data layers")
                assertTrue(pathA.relativePath in asciiHits)
                assertFalse(pathB.relativePath in asciiHits)

                val cjkHits = store.queryCandidatePaths(vaultId, "笔记检索")
                assertTrue(pathA.relativePath in cjkHits)

                val updatedDocB = IndexedKeywordDocument(
                    path = pathB,
                    fingerprint = fp2,
                    metaHash = KeywordFtsStore.computeMetaHash("Daily Journal", setOf("journal")),
                    tokens = KeywordFtsStore.buildDocumentTokens(
                        title = "Daily Journal",
                        tags = setOf("journal"),
                        rawText = "Updated content mentioning Jetpack Compose.",
                    ),
                )
                store.applyBatch(vaultId, upserts = listOf(updatedDocB), removed = listOf(pathA))

                assertTrue(pathB.relativePath in store.queryCandidatePaths(vaultId, "Compose"))
                assertFalse(pathB.relativePath in store.queryCandidatePaths(vaultId, "coffee"))
                assertFalse(pathA.relativePath in store.queryCandidatePaths(vaultId, "Multiplatform"))
                store.evictCache()
            }

            KeywordFtsStore(dbFile).use { reopened ->
                val persisted = reopened.queryCandidatePaths(vaultId, "Compose")
                assertEquals(setOf(pathB.relativePath), persisted)
                assertEquals(fp2, reopened.indexedMetadata(vaultId)[pathB.relativePath]?.fingerprint)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun keywordSearcherMatchesFullTextViaSharedFtsStore() = runTest {
        val dir = Files.createTempDirectory("looma-searcher-test").toFile()
        val vaultDir = File(dir, "vault").apply { mkdirs() }
        val dbFile = File(dir, "keyword-fts.db")
        val vault = Vault(VaultId("v-search"), vaultDir.canonicalPath)
        val file = File(vaultDir, "guide.md")
        file.writeText("# Looma Guide\n\nThis note explains full-text indexing on Desktop.\n")
        val entry = NoteEntry(
            id = NoteId(vault.id, NotePath("guide.md")),
            title = "Looma Guide",
            modifiedAt = Instant.ofEpochMilli(file.lastModified()),
            tags = emptySet(),
            coverPath = null,
            markdownSnippet = "",
        )

        val provider = object : VaultProvider {
            override suspend fun requireCurrentVault(): Vault = vault
        }
        try {
            KeywordFtsStore(dbFile).use { store ->
                val searcher = KeywordSearcher(provider, NoteFiles(), store)
                val hits = searcher.search("indexing", listOf(entry))
                assertEquals(1, hits.size)
                assertEquals(NotePath("guide.md"), hits.first().id.path)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun warmInteractiveSearchesPerformZeroDiskStatChecksOnNonMatchingNotes() = runBlocking {
        val dir = Files.createTempDirectory("looma-warm-stat-test").toFile()
        val vaultDir = File(dir, "vault").apply { mkdirs() }
        val dbFile = File(dir, "keyword-fts.db")
        val vault = Vault(VaultId("v-warm"), vaultDir.canonicalPath)
        val matchingIndices = setOf(4, 21, 47)
        val candidates = (0 until 60).map { i ->
            val relPath = "notes/note-$i.md"
            val file = File(vaultDir, relPath)
            file.parentFile?.mkdirs()
            val text = if (i in matchingIndices) {
                "Experiment $i mentions quantum_entanglement_token in detail."
            } else {
                "Daily journal entry $i with routine status update."
            }
            file.writeText(text)
            NoteEntry(
                id = NoteId(vault.id, NotePath(relPath)),
                title = "Note $i",
                modifiedAt = Instant.ofEpochMilli(file.lastModified()),
                tags = setOf("journal"),
                coverPath = null,
                markdownSnippet = "",
            )
        }
        val provider = object : VaultProvider {
            override suspend fun requireCurrentVault(): Vault = vault
        }
        val statCalls = AtomicInteger(0)
        try {
            KeywordFtsStore(dbFile).use { store ->
                val searcher = KeywordSearcher(
                    vaults = provider,
                    files = NoteFiles(),
                    ftsStore = store,
                    readFileAttributes = { path ->
                        statCalls.incrementAndGet()
                        Files.readAttributes(path, BasicFileAttributes::class.java)
                    },
                )

                searcher.reconcile(candidates)
                assertEquals(candidates.size, statCalls.get())

                statCalls.set(0)
                val firstHits = searcher.search(
                    query = "quantum_entanglement_token",
                    candidates = candidates,
                    reconcileMode = KeywordReconcileMode.IF_UNRECONCILED,
                )
                val secondHits = searcher.search(
                    query = "quantum_entanglement_token",
                    candidates = candidates,
                    reconcileMode = KeywordReconcileMode.IF_UNRECONCILED,
                )
                assertEquals(matchingIndices.size, firstHits.size)
                assertEquals(firstHits, secondHits)
                assertEquals(0, statCalls.get())

                val addedPath = "notes/live-added.md"
                val addedFile = File(vaultDir, addedPath)
                addedFile.writeText("Newly saved note with plasma_telemetry_signal inside.")
                val addedEntry = NoteEntry(
                    id = NoteId(vault.id, NotePath(addedPath)),
                    title = "Live Added",
                    modifiedAt = Instant.ofEpochMilli(addedFile.lastModified()),
                    tags = emptySet(),
                    coverPath = null,
                    markdownSnippet = "",
                )
                searcher.applyIndexChange(
                    IndexChange.Updated(
                        vault = vault,
                        upserts = listOf(addedEntry),
                        removed = emptyList(),
                        version = 1L,
                    ),
                )

                statCalls.set(0)
                val liveHits = searcher.search(
                    query = "plasma_telemetry_signal",
                    candidates = candidates + addedEntry,
                    reconcileMode = KeywordReconcileMode.IF_UNRECONCILED,
                )
                assertEquals(1, liveHits.size)
                assertEquals(addedEntry.id, liveHits.single().id)
                assertEquals(0, statCalls.get())

                searcher.clearReconciliationState()
                statCalls.set(0)
                val afterClear = searcher.search(
                    query = "quantum_entanglement_token",
                    candidates = candidates,
                    reconcileMode = KeywordReconcileMode.IF_UNRECONCILED,
                )
                assertEquals(matchingIndices.size, afterClear.size)
                assertEquals(candidates.size, statCalls.get())

                statCalls.set(0)
                val warmAgain = searcher.search(
                    query = "quantum_entanglement_token",
                    candidates = candidates,
                    reconcileMode = KeywordReconcileMode.IF_UNRECONCILED,
                )
                assertEquals(matchingIndices.size, warmAgain.size)
                assertEquals(0, statCalls.get())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun singleFlightReconcileCoalescesConcurrentScansAndSearchCancelPreservesStore() = runBlocking {
        val dir = Files.createTempDirectory("looma-singleflight-test").toFile()
        val vaultDir = File(dir, "vault").apply { mkdirs() }
        val dbFile = File(dir, "keyword-fts.db")
        val vault = Vault(VaultId("v-sf"), vaultDir.canonicalPath)
        val candidates = (0 until 20).map { i ->
            val relPath = "notes/sf-$i.md"
            val file = File(vaultDir, relPath)
            file.parentFile?.mkdirs()
            val text = if (i == 7) {
                "Single-flight target_signal_token body."
            } else {
                "Ordinary note $i."
            }
            file.writeText(text)
            NoteEntry(
                id = NoteId(vault.id, NotePath(relPath)),
                title = "SF $i",
                modifiedAt = Instant.ofEpochMilli(file.lastModified()),
                tags = emptySet(),
                coverPath = null,
                markdownSnippet = "",
            )
        }
        val provider = object : VaultProvider {
            override suspend fun requireCurrentVault(): Vault = vault
        }
        val enteredStat = CountDownLatch(1)
        val releaseStat = CountDownLatch(1)
        val statCalls = AtomicInteger(0)
        try {
            KeywordFtsStore(dbFile).use { store ->
                val searcher = KeywordSearcher(
                    vaults = provider,
                    files = NoteFiles(),
                    ftsStore = store,
                    readFileAttributes = { path ->
                        if (statCalls.incrementAndGet() == 1) {
                            enteredStat.countDown()
                            releaseStat.await(5, TimeUnit.SECONDS)
                        }
                        Files.readAttributes(path, BasicFileAttributes::class.java)
                    },
                )

                val firstReconcile = async(Dispatchers.IO) { searcher.reconcile(candidates) }
                assertTrue(enteredStat.await(5, TimeUnit.SECONDS))
                val secondReconcile = async(Dispatchers.IO) { searcher.reconcile(candidates) }
                val cancelledSearch = launch(Dispatchers.IO) {
                    searcher.search(
                        query = "target_signal_token",
                        candidates = candidates,
                        reconcileMode = KeywordReconcileMode.IF_UNRECONCILED,
                    )
                }

                cancelledSearch.cancelAndJoin()
                releaseStat.countDown()
                firstReconcile.await()
                secondReconcile.await()

                assertEquals(candidates.size, statCalls.get())

                statCalls.set(0)
                val hits = searcher.search(
                    query = "target_signal_token",
                    candidates = candidates,
                    reconcileMode = KeywordReconcileMode.IF_UNRECONCILED,
                )
                assertEquals(1, hits.size)
                assertEquals(NotePath("notes/sf-7.md"), hits.single().id.path)
                assertEquals(0, statCalls.get())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun switchingActiveVaultClearsPriorVaultReconciliationState() = runBlocking {
        val dir = Files.createTempDirectory("looma-vault-switch-test").toFile()
        val vaultADir = File(dir, "vault-a").apply { mkdirs() }
        val vaultBDir = File(dir, "vault-b").apply { mkdirs() }
        val dbFile = File(dir, "keyword-fts.db")
        val vaultA = Vault(VaultId("vault-a"), vaultADir.canonicalPath)
        val vaultB = Vault(VaultId("vault-b"), vaultBDir.canonicalPath)
        val fileA = File(vaultADir, "a.md").apply { writeText("Vault A alpha_beacon_token.") }
        val fileB = File(vaultBDir, "b.md").apply { writeText("Vault B beta_beacon_token.") }
        val entryA = NoteEntry(
            id = NoteId(vaultA.id, NotePath("a.md")),
            title = "A",
            modifiedAt = Instant.ofEpochMilli(fileA.lastModified()),
            tags = emptySet(),
            coverPath = null,
            markdownSnippet = "",
        )
        val entryB = NoteEntry(
            id = NoteId(vaultB.id, NotePath("b.md")),
            title = "B",
            modifiedAt = Instant.ofEpochMilli(fileB.lastModified()),
            tags = emptySet(),
            coverPath = null,
            markdownSnippet = "",
        )
        val activeVault = AtomicReference(vaultA)
        val provider = object : VaultProvider {
            override suspend fun requireCurrentVault(): Vault = activeVault.get()
        }
        val statCalls = AtomicInteger(0)
        try {
            KeywordFtsStore(dbFile).use { store ->
                val searcher = KeywordSearcher(
                    vaults = provider,
                    files = NoteFiles(),
                    ftsStore = store,
                    readFileAttributes = { path ->
                        statCalls.incrementAndGet()
                        Files.readAttributes(path, BasicFileAttributes::class.java)
                    },
                )

                searcher.reconcile(listOf(entryA))
                assertEquals(1, statCalls.get())

                statCalls.set(0)
                assertEquals(
                    1,
                    searcher.search("alpha_beacon_token", listOf(entryA), reconcileMode = KeywordReconcileMode.IF_UNRECONCILED).size,
                )
                assertEquals(0, statCalls.get())

                activeVault.set(vaultB)
                statCalls.set(0)
                assertEquals(
                    1,
                    searcher.search("beta_beacon_token", listOf(entryB), reconcileMode = KeywordReconcileMode.IF_UNRECONCILED).size,
                )
                assertEquals(1, statCalls.get())

                activeVault.set(vaultA)
                statCalls.set(0)
                assertEquals(
                    1,
                    searcher.search("alpha_beacon_token", listOf(entryA), reconcileMode = KeywordReconcileMode.IF_UNRECONCILED).size,
                )
                assertEquals(1, statCalls.get())
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}

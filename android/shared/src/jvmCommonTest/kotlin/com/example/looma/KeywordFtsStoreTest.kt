package com.example.looma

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
import com.example.looma.feature.search.data.KeywordSearcher
import java.io.File
import java.nio.file.Files
import java.time.Instant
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
}

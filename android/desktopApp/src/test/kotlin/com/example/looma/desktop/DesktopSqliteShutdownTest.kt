package com.example.looma.desktop

import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.NotePath
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.agent.data.memory.SqliteMemoryService
import com.example.looma.feature.agent.data.session.AgentSessionDatabase
import com.example.looma.feature.search.data.IndexedKeywordDocument
import com.example.looma.feature.search.data.SearchDatabase
import com.example.looma.feature.search.data.SearchHistoryEntity
import com.example.looma.feature.sync.data.SyncDatabase
import com.example.looma.feature.sync.domain.S3SyncConfig
import com.google.adk.kt.memory.MemoryEntry
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DesktopSqliteShutdownTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("looma-desktop-sqlite-shutdown").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun desktopGraphCloseTruncatesWalAcrossAllSevenSqliteStores() = runBlocking {
        verifyDesktopShutdown(cancelScopeBeforeClose = false, suffix = "direct-close")
    }

    @Test
    fun desktopShutdownAfterAppScopeCancelTruncatesWalAcrossAllSevenSqliteStores() = runBlocking {
        verifyDesktopShutdown(cancelScopeBeforeClose = true, suffix = "cancel-then-close")
    }

    @Test
    fun desktopBindingsCloseDoesNotInitializeLazyDatabases() {
        val baseDir = File(tempDir, "uninit-base").apply { mkdirs() }
        val vaultDir = File(tempDir, "uninit-vault").apply { mkdirs() }
        val appPaths = AppPaths(baseDir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = scope,
            appPaths = appPaths,
        )
        try {
            scope.cancel()
            desktopApp.close()
        } finally {
            scope.cancel()
        }

        assertFalse(File(baseDir, "databases").exists())
        assertFalse(File(baseDir, "keyword-search").exists())
        assertFalse(File(baseDir, "semantic-search").exists())
    }

    private suspend fun verifyDesktopShutdown(cancelScopeBeforeClose: Boolean, suffix: String) {
        val baseDir = File(tempDir, "base-$suffix").apply { mkdirs() }
        val vaultDir = File(tempDir, "vault-$suffix").apply { mkdirs() }
        val appPaths = AppPaths(baseDir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = scope,
            appPaths = appPaths,
        )

        val indexDbFile = File(appPaths.databasePath(IndexDatabase.DATABASE_NAME))
        val syncDbFile = File(appPaths.databasePath(SyncDatabase.DATABASE_NAME))
        val sessionDbFile = File(appPaths.databasePath(AgentSessionDatabase.DATABASE_NAME))
        val searchDbFile = File(appPaths.databasePath(SearchDatabase.DATABASE_NAME))
        val memoryDbFile = File(appPaths.databasePath(SqliteMemoryService.DATABASE_NAME))
        val keywordDbFile = File(appPaths.noBackupSubdirPath("keyword-search"), "keyword-fts.db")
        val vectorDbFile: File

        try {
            val graph = desktopApp.graph
            val bindings = desktopApp.bindings
            val vault = desktopApp.vaultProvider.requireCurrentVault()

            graph.notes.create(title = "Wal Note", content = "# Wal Note\n\nContent #tag")
            graph.noteIndex.refresh(force = true)

            val syncRepo = checkNotNull(graph.syncRepository)
            syncRepo.saveConfig(
                S3SyncConfig(
                    endpoint = "https://example.r2.cloudflarestorage.com",
                    region = "auto",
                    bucket = "looma-test",
                    accessKey = "test-access",
                    secretKey = "test-secret",
                    remotePrefix = "notes",
                ),
            )
            syncRepo.status.first { it.targetKey != null }

            val sessionService = bindings.createAgentSessionService()
            sessionService.createSession(
                key = SessionKey(appName = "looma", userId = vault.id.value, id = "s1"),
                state = mapOf("topic" to "wal"),
            )

            val searchDb = checkNotNull(graph.searchDatabase)
            searchDb.history().upsert(
                SearchHistoryEntity(
                    vaultId = vault.id.value,
                    key = "wal",
                    query = "wal",
                    lastUsedAt = 1_700_000_000_000L,
                ),
            )

            val memoryService = bindings.createAgentMemoryService()
            memoryService.addMemory(
                appName = "looma",
                userId = vault.id.value,
                memories = listOf(
                    MemoryEntry(
                        content = Content(role = Role.USER, parts = listOf(Part(text = "Remember WAL checkpoint"))),
                        id = "mem-1",
                        author = "user",
                        timestamp = "1700000000000",
                    ),
                ),
                customMetadata = null,
            )

            val keywordStore = checkNotNull(graph.keywordFtsStore)
            keywordStore.applyBatch(
                vaultId = vault.id,
                upserts = listOf(
                    IndexedKeywordDocument(
                        path = NotePath("Wal Note.md"),
                        fingerprint = FileFingerprint(64L, 1_700_000_000_000L),
                        metaHash = 7,
                        tokens = "wal note content",
                    ),
                ),
                removed = emptyList(),
            )

            val semantic = checkNotNull(graph.semanticSearch)
            vectorDbFile = semantic.store.databaseFile
            semantic.store.mark(vault.id, listOf(NotePath("Wal Note.md")))

            assertWalPresentWithData(indexDbFile)
            assertWalPresentWithData(syncDbFile)
            assertWalPresentWithData(sessionDbFile)
            assertWalPresentWithData(searchDbFile)
            assertWalPresentWithData(memoryDbFile)
            assertWalPresentWithData(keywordDbFile)
            assertWalPresentWithData(vectorDbFile)
        } finally {
            if (cancelScopeBeforeClose) {
                scope.cancel()
                scope.coroutineContext[Job]?.join()
            }
            desktopApp.close()
            scope.cancel()
        }

        assertWalTruncated(indexDbFile)
        assertWalTruncated(syncDbFile)
        assertWalTruncated(sessionDbFile)
        assertWalTruncated(searchDbFile)
        assertWalTruncated(memoryDbFile)
        assertWalTruncated(keywordDbFile)
        assertWalTruncated(vectorDbFile)
    }

    private fun assertWalPresentWithData(dbFile: File) {
        val walFile = File("${dbFile.path}-wal")
        assertTrue("Expected WAL file to exist before close: ${walFile.path}", walFile.isFile)
        assertTrue("Expected WAL file to have data before close: ${walFile.path}", walFile.length() > 0L)
    }

    private fun assertWalTruncated(dbFile: File) {
        val walFile = File("${dbFile.path}-wal")
        assertTrue(
            "Expected WAL file to be absent or truncated after close: ${walFile.path} (length=${walFile.length()})",
            !walFile.exists() || walFile.length() == 0L,
        )
    }
}

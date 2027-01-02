package com.example.looma.core.storage

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.RoomDatabase
import androidx.room.useWriterConnection
import com.example.looma.LoomaGraph
import com.example.looma.LoomaPlatformBindings
import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.feature.agent.data.session.AgentSessionDatabase
import com.example.looma.feature.search.data.IndexedKeywordDocument
import com.example.looma.feature.search.data.SearchDatabase
import com.example.looma.feature.search.data.SearchHistoryEntity
import com.example.looma.feature.search.data.semantic.SemanticSearchRepository
import com.example.looma.feature.search.data.semantic.SemanticWorkPort
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import com.example.looma.feature.sync.data.SyncDatabase
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SqliteHardeningDesktopTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("looma-sqlite-hardening-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun roomDatabasesConfigureBusyTimeoutTo5000() = runBlocking {
        val appPaths = AppPaths(File(tempDir, "busy-timeout"))
        val databases: List<Pair<String, RoomDatabase>> = listOf(
            "IndexDatabase" to IndexDatabase.build(appPaths),
            "SyncDatabase" to SyncDatabase.build(appPaths),
            "AgentSessionDatabase" to AgentSessionDatabase.build(appPaths),
            "SearchDatabase" to SearchDatabase.build(appPaths),
        )
        try {
            for ((name, db) in databases) {
                val writerTimeout = db.useWriterConnection { transactor ->
                    transactor.usePrepared("PRAGMA busy_timeout") { stmt ->
                        check(stmt.step())
                        stmt.getInt(0)
                    }
                }
                assertEquals(
                    "Expected $name writer busy_timeout to be $SQLITE_BUSY_TIMEOUT_MS",
                    SQLITE_BUSY_TIMEOUT_MS,
                    writerTimeout,
                )
            }
        } finally {
            databases.forEach { (_, db) -> db.checkpointAndCloseBestEffort() }
        }
    }

    @Test
    fun loomaGraphCloseTruncatesWalForInitializedStoresAndSkipsUninitializedLazyStores() = runBlocking {
        val initializedPaths = AppPaths(File(tempDir, "graph-initialized"))
        val vaultDir = File(tempDir, "vault").apply { mkdirs() }
        val vault = Vault(VaultId("vault-1"), vaultDir.canonicalPath)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val graph = LoomaGraph.create(createBindings(scope, initializedPaths, vault))

        val searchDbFile = File(initializedPaths.databasePath(SearchDatabase.DATABASE_NAME))
        val keywordDbFile = File(initializedPaths.noBackupSubdirPath("keyword-search"), "keyword-fts.db")
        val vectorDbFile: File

        try {
            val searchDb = checkNotNull(graph.searchDatabase)
            searchDb.history().upsert(
                SearchHistoryEntity(
                    vaultId = vault.id.value,
                    key = "k1",
                    query = "sqlite hardening",
                    lastUsedAt = 1_700_000_000_000L,
                ),
            )

            val keywordStore = checkNotNull(graph.keywordFtsStore)
            keywordStore.applyBatch(
                vaultId = vault.id,
                upserts = listOf(
                    IndexedKeywordDocument(
                        path = NotePath("note.md"),
                        fingerprint = FileFingerprint(128L, 1_700_000_000_000L),
                        metaHash = 42,
                        tokens = "sqlite wal checkpoint",
                    ),
                ),
                removed = emptyList(),
            )

            val semantic = checkNotNull(graph.semanticSearch)
            vectorDbFile = semantic.store.databaseFile
            semantic.store.mark(vault.id, listOf(NotePath("note.md")))

            assertWalPresentWithData(searchDbFile)
            assertWalPresentWithData(keywordDbFile)
            assertWalPresentWithData(vectorDbFile)
        } finally {
            graph.close()
            scope.cancel()
        }

        assertWalTruncated(searchDbFile)
        assertWalTruncated(keywordDbFile)
        assertWalTruncated(vectorDbFile)

        val uninitializedDir = File(tempDir, "graph-uninitialized")
        val uninitializedPaths = AppPaths(uninitializedDir)
        val uninitScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val uninitGraph = LoomaGraph.create(createBindings(uninitScope, uninitializedPaths, vault))
        try {
            uninitGraph.close()
        } finally {
            uninitScope.cancel()
        }

        assertFalse(File(uninitializedDir, "databases").exists())
        assertFalse(File(uninitializedDir, "keyword-search").exists())
        assertFalse(File(uninitializedDir, "semantic-search").exists())
    }

    @Test
    fun preferencesDataStoreRecoversFromCorruptedFileWithEmptyPreferences() = runBlocking {
        val appPaths = AppPaths(File(tempDir, "corrupt-datastore"))
        val storeName = "corrupt_recovery_prefs"
        val prefsFile = File(appPaths.dataStorePath(storeName))
        prefsFile.parentFile?.mkdirs()
        prefsFile.writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x7F, 0x01, 0x02, 0x03))

        val store = LoomaPreferencesDataStore.getOrCreate(appPaths, storeName)
        val recovered = store.data.first()
        assertEquals(emptyPreferences(), recovered)

        val key = stringPreferencesKey("status")
        store.edit { it[key] = "recovered" }
        assertEquals("recovered", store.data.first()[key])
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

    private fun createBindings(
        scope: CoroutineScope,
        appPaths: AppPaths,
        vault: Vault,
    ): LoomaPlatformBindings = object : LoomaPlatformBindings {
        override val appScope: CoroutineScope = scope
        override val appPaths: AppPaths = appPaths
        override val vaults: VaultProvider = object : VaultProvider {
            override val currentVault: Flow<Vault?> = MutableStateFlow(vault)
            override suspend fun requireCurrentVault(): Vault = vault
        }

        override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort = InMemoryIndexStore(noteFiles)

        override fun createSemanticSearchRepository(
            noteIndex: NoteIndex,
            noteFiles: NoteFiles,
        ): SemanticSearchRepository = SemanticSearchRepository(
            appPaths = appPaths,
            vaults = vaults,
            noteIndex = noteIndex,
            files = noteFiles,
            session = LocalModelSession(lowMemory = { false }),
            scope = scope,
            workFactory = { _, _ -> NoOpSemanticWorkPort },
            embedderFactory = { error("Unused in test") },
            modelAvailable = { false },
        )
    }

    private object NoOpSemanticWorkPort : SemanticWorkPort {
        override val supported: Boolean = false
        override val modelState: Flow<SemanticWorkState> = emptyFlow()
        override val indexState: Flow<SemanticWorkState> = emptyFlow()
        override val hasIndex: Flow<Boolean> = MutableStateFlow(false)
        override suspend fun enqueueDownload() = Unit
        override suspend fun cancelDownload() = Unit
        override suspend fun enqueueIndex() = Unit
        override suspend fun enqueueUpdates(vault: Vault) = Unit
        override suspend fun cancelIndex() = Unit
        override suspend fun cancelIndex(vaultId: VaultId) = Unit
        override suspend fun notifyModelChanged() = Unit
    }
}

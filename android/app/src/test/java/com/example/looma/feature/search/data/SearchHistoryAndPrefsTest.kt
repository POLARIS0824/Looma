//package com.example.looma.feature.search.data
//
//import android.app.Application
//import android.content.Context
//import android.os.Environment
//import androidx.room.Room
//import androidx.test.core.app.ApplicationProvider
//import com.example.looma.core.vault.VaultRepository
//import com.example.looma.core.vault.VaultStorageAccess
//import com.example.looma.core.localmodel.EmbeddingBackend
//import com.example.looma.feature.search.data.semantic.EmbeddingModelCatalog
//import java.io.File
//import java.util.UUID
//import kotlinx.coroutines.CoroutineScope
//import kotlinx.coroutines.Dispatchers
//import kotlinx.coroutines.SupervisorJob
//import kotlinx.coroutines.cancel
//import kotlinx.coroutines.flow.first
//import kotlinx.coroutines.runBlocking
//import kotlinx.coroutines.withTimeout
//import org.junit.After
//import org.junit.Assert.assertEquals
//import org.junit.Assert.assertFalse
//import org.junit.Assert.assertNull
//import org.junit.Assert.assertTrue
//import org.junit.Before
//import org.junit.Test
//import org.junit.runner.RunWith
//import org.robolectric.RobolectricTestRunner
//import org.robolectric.Shadows
//import org.robolectric.annotation.Config
//import org.robolectric.shadows.ShadowEnvironment
//
//@RunWith(RobolectricTestRunner::class)
//@Config(sdk = [29])
//class SearchHistoryAndPrefsTest {
//    private lateinit var context: Context
//    private lateinit var db: SearchDatabase
//    private lateinit var scope: CoroutineScope
//    private lateinit var vaultDirA: File
//    private lateinit var vaultDirB: File
//
//    private fun resetPreferences() = runBlocking {
//        val prefs = SearchPreferences(context)
//        prefs.setEmbeddingBackend(EmbeddingBackend.CPU)
//        withTimeout(5_000) {
//            prefs.embeddingBackend.first { it == EmbeddingBackend.CPU }
//        }
//    }
//
//    @Before
//    fun setUp() {
//        val app = ApplicationProvider.getApplicationContext<Application>()
//        context = app
//        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
//        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
//        db = Room.inMemoryDatabaseBuilder(context, SearchDatabase::class.java)
//            .allowMainThreadQueries()
//            .build()
//        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
//        vaultDirA = File(Environment.getExternalStorageDirectory(), "looma-search-a-${UUID.randomUUID()}").apply {
//            mkdirs()
//        }
//        vaultDirB = File(Environment.getExternalStorageDirectory(), "looma-search-b-${UUID.randomUUID()}").apply {
//            mkdirs()
//        }
//        resetPreferences()
//    }
//
//    @After
//    fun tearDown() {
//        resetPreferences()
//        scope.cancel()
//        db.close()
//        vaultDirA.deleteRecursively()
//        vaultDirB.deleteRecursively()
//    }
//
//    @Test
//    fun recordNormalizesDeduplicatesCapsLengthAndIgnoresBlankQueries() = runBlocking {
//        val vaults = VaultRepository(context, VaultStorageAccess(context), scope)
//        assertNull(vaults.connect(vaultDirA))
//        val repo = SearchHistoryRepository(vaults, db.history())
//
//        repo.record("")
//        repo.record("   \t\n  ")
//        assertTrue(repo.recent().isEmpty())
//
//        repo.record("  Kotlin   Coroutines  ")
//        Thread.sleep(2)
//        repo.record("kotlin coroutines")
//        assertEquals(1, repo.recent().size)
//        assertEquals("kotlin coroutines", repo.recent().single())
//
//        val longQuery = "a".repeat(150)
//        Thread.sleep(2)
//        repo.record(longQuery)
//        val recent = repo.recent()
//        assertEquals(2, recent.size)
//        assertEquals(120, recent.first().length)
//        assertEquals("a".repeat(120), recent.first())
//    }
//
//    @Test
//    fun recordPrunesEntriesBeyondTwentyMostRecent() = runBlocking {
//        val vaults = VaultRepository(context, VaultStorageAccess(context), scope)
//        assertNull(vaults.connect(vaultDirA))
//        val vaultId = vaults.requireCurrentVault().id.value
//        val repo = SearchHistoryRepository(vaults, db.history())
//
//        for (index in 0 until 25) {
//            repo.record("query-$index")
//            Thread.sleep(2)
//        }
//
//        val allStored = db.history().recent(vaultId, 50)
//        assertEquals(20, allStored.size)
//        assertEquals("query-24", allStored.first())
//        assertEquals("query-5", allStored.last())
//        assertFalse(allStored.contains("query-0"))
//        assertFalse(allStored.contains("query-4"))
//
//        val recent = repo.recent()
//        assertTrue(recent.isNotEmpty())
//        assertTrue(recent.size <= 20)
//        assertEquals("query-24", recent.first())
//    }
//
//    @Test
//    fun historyIsIsolatedPerVault() = runBlocking {
//        val vaults = VaultRepository(context, VaultStorageAccess(context), scope)
//        val repo = SearchHistoryRepository(vaults, db.history())
//
//        assertNull(vaults.connect(vaultDirA))
//        repo.record("vault-a-query")
//        assertEquals(listOf("vault-a-query"), repo.recent())
//
//        assertNull(vaults.connect(vaultDirB))
//        assertTrue(repo.recent().isEmpty())
//        repo.record("vault-b-query")
//        assertEquals(listOf("vault-b-query"), repo.recent())
//
//        assertNull(vaults.connect(vaultDirA))
//        assertEquals(listOf("vault-a-query"), repo.recent())
//    }
//
//    @Test
//    fun searchPreferencesDefaultsToCpuAndPersistsUpdates() = runBlocking {
//        val prefs = SearchPreferences(context)
//
//        val initial = withTimeout(5_000) { prefs.embeddingBackend.first() }
//        assertEquals(EmbeddingBackend.CPU, initial)
//
//        prefs.setEmbeddingBackend(EmbeddingBackend.NPU)
//        val updatedToNpu = withTimeout(5_000) {
//            prefs.embeddingBackend.first { it == EmbeddingBackend.NPU }
//        }
//        assertEquals(EmbeddingBackend.NPU, updatedToNpu)
//
//        prefs.setEmbeddingBackend(EmbeddingBackend.GPU)
//        val updatedToGpu = withTimeout(5_000) {
//            prefs.embeddingBackend.first { it == EmbeddingBackend.GPU }
//        }
//        assertEquals(EmbeddingBackend.GPU, updatedToGpu)
//    }
//
//    @Test
//    fun embeddingModelCatalogProvidesValidCpuSpecAndEffectiveBackendFallback() {
//        val hexSha256 = Regex("^[0-9a-f]{64}$")
//
//        assertTrue(EmbeddingModelCatalog.VECTOR_SPACE_ID.matches(hexSha256))
//
//        val cpuSpec = EmbeddingModelCatalog.resolve(EmbeddingBackend.CPU)
//        assertTrue(cpuSpec.fileName.isNotBlank())
//        assertTrue(cpuSpec.bytes > 0L)
//        assertTrue(cpuSpec.sha256.matches(hexSha256))
//        assertTrue(cpuSpec.url.startsWith("https://"))
//        assertTrue(cpuSpec.url.endsWith(cpuSpec.fileName))
//
//        assertFalse(EmbeddingModelCatalog.supportsNpu())
//        assertEquals(EmbeddingBackend.CPU, EmbeddingModelCatalog.effectiveBackend(EmbeddingBackend.CPU))
//        assertEquals(EmbeddingBackend.GPU, EmbeddingModelCatalog.effectiveBackend(EmbeddingBackend.GPU))
//        assertEquals(EmbeddingBackend.CPU, EmbeddingModelCatalog.effectiveBackend(EmbeddingBackend.NPU))
//        assertEquals(cpuSpec, EmbeddingModelCatalog.resolve(EmbeddingBackend.NPU))
//        assertEquals(cpuSpec, EmbeddingModelCatalog.resolve(EmbeddingBackend.GPU))
//    }
//}

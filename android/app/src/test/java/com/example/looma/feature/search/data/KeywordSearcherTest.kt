//package com.example.looma.feature.search.data
//
//import android.app.Application
//import android.content.Context
//import android.os.Environment
//import androidx.room.Room
//import androidx.test.core.app.ApplicationProvider
//import com.example.looma.core.index.IndexStore
//import com.example.looma.core.index.NoteIndex
//import com.example.looma.core.index.db.IndexDatabase
//import com.example.looma.core.model.NotePath
//import com.example.looma.core.note.MAX_MARKDOWN_BYTES
//import com.example.looma.core.note.NoteFiles
//import com.example.looma.core.note.NoteStore
//import com.example.looma.core.vault.VaultRepository
//import com.example.looma.core.vault.VaultStorageAccess
//import java.io.File
//import java.util.UUID
//import kotlinx.coroutines.CoroutineScope
//import kotlinx.coroutines.Dispatchers
//import kotlinx.coroutines.ExperimentalCoroutinesApi
//import kotlinx.coroutines.SupervisorJob
//import kotlinx.coroutines.cancel
//import kotlinx.coroutines.runBlocking
//import kotlinx.coroutines.test.UnconfinedTestDispatcher
//import kotlinx.coroutines.test.resetMain
//import kotlinx.coroutines.test.setMain
//import org.junit.After
//import org.junit.Assert.assertEquals
//import org.junit.Assert.assertNotNull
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
//@OptIn(ExperimentalCoroutinesApi::class)
//@RunWith(RobolectricTestRunner::class)
//@Config(sdk = [29])
//class KeywordSearcherTest {
//    private lateinit var app: Application
//    private lateinit var context: Context
//    private lateinit var db: IndexDatabase
//    private lateinit var scope: CoroutineScope
//    private lateinit var vaultDir: File
//    private lateinit var vaults: VaultRepository
//    private lateinit var files: NoteFiles
//    private lateinit var noteStore: NoteStore
//    private lateinit var noteIndex: NoteIndex
//    private lateinit var searcher: KeywordSearcher
//
//    @Before
//    fun setUp() {
//        Dispatchers.setMain(UnconfinedTestDispatcher())
//        app = ApplicationProvider.getApplicationContext()
//        context = app
//        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
//        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
//        db = Room.inMemoryDatabaseBuilder(context, IndexDatabase::class.java)
//            .allowMainThreadQueries()
//            .build()
//        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
//        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-search-${UUID.randomUUID()}").apply {
//            mkdirs()
//        }
//        vaults = VaultRepository(context, VaultStorageAccess(context), scope)
//        runBlocking {
//            assertNull(vaults.connect(vaultDir))
//        }
//        files = NoteFiles()
//        val indexStore = IndexStore(db, files)
//        noteStore = NoteStore(vaults, indexStore)
//        noteIndex = NoteIndex(indexStore, files, vaults, noteStore, scope)
//        searcher = KeywordSearcher(vaults, noteIndex, files)
//    }
//
//    @After
//    fun tearDown() {
//        scope.cancel()
//        db.close()
//        vaultDir.deleteRecursively()
//        Dispatchers.resetMain()
//    }
//
//    @Test
//    fun searchesTitleTagsAndDiskBodyAcrossRootAndNestedFolders() = runBlocking {
//        File(vaultDir, "Alpha Roadmap.md").writeText("Planning milestones for Q4.")
//        File(vaultDir, "projects/android").mkdirs()
//        File(vaultDir, "projects/android/ui.md").writeText(
//            """
//            ---
//            tags: [jetpack, compose]
//            ---
//            Building adaptive layouts.
//            """.trimIndent(),
//        )
//        File(vaultDir, "notes/physics").mkdirs()
//        File(vaultDir, "notes/physics/quantum.md").writeText(
//            "Observed quantum entanglement across distant photons.",
//        )
//
//        noteIndex.refresh()
//
//        val titleHits = searcher.search("Alpha")
//        assertEquals(listOf(NotePath("Alpha Roadmap.md")), titleHits.map { it.id.path })
//        assertNotNull(titleHits.single().title)
//
//        val tagHits = searcher.search("compose")
//        assertEquals(listOf(NotePath("projects/android/ui.md")), tagHits.map { it.id.path })
//        assertTrue(tagHits.single().tags.isNotEmpty())
//
//        val bodyHits = searcher.search("entanglement")
//        assertEquals(listOf(NotePath("notes/physics/quantum.md")), bodyHits.map { it.id.path })
//        assertTrue(bodyHits.single().body.isNotEmpty())
//        assertTrue(bodyHits.single().body.any { "entanglement" in it.text })
//    }
//
//    @Test
//    fun respectsLimitAndReturnsEmptyForBlankQuery() = runBlocking {
//        File(vaultDir, "one.md").writeText("Shared keyword appears here.")
//        File(vaultDir, "two.md").writeText("Shared keyword appears again.")
//        File(vaultDir, "sub").mkdirs()
//        File(vaultDir, "sub/three.md").writeText("Shared keyword in nested folder.")
//        File(vaultDir, "sub/four.md").writeText("Shared keyword fourth match.")
//
//        noteIndex.refresh()
//
//        assertTrue(searcher.search("").isEmpty())
//        assertTrue(searcher.search("   \t\n  ").isEmpty())
//        assertTrue(searcher.search("keyword", limit = 0).isEmpty())
//
//        val limited = searcher.search("keyword", limit = 2)
//        assertEquals(2, limited.size)
//
//        val all = searcher.search("keyword")
//        assertEquals(4, all.size)
//    }
//
//    @Test
//    fun picksUpExternalFileEditsOnDiskWithoutIndexRescan() = runBlocking {
//        val noteFile = File(vaultDir, "journal.md")
//        noteFile.writeText("Morning thoughts before editing.")
//        noteIndex.refresh()
//
//        assertTrue(searcher.search("stellardrift").isEmpty())
//
//        noteFile.writeText("Morning thoughts updated externally with stellardrift.")
//
//        val hits = searcher.search("stellardrift")
//        assertEquals(listOf(NotePath("journal.md")), hits.map { it.id.path })
//        assertTrue(hits.single().body.any { "stellardrift" in it.text })
//    }
//
//    @Test
//    fun skipsFilesOverMaxMarkdownBytesGracefully() = runBlocking {
//        val oversized = File(vaultDir, "huge.md")
//        val header = "needle inside oversized file\n".toByteArray(Charsets.UTF_8)
//        val payload = ByteArray(MAX_MARKDOWN_BYTES.toInt() + 1024) { 'a'.code.toByte() }
//        header.copyInto(payload, destinationOffset = 0)
//        oversized.writeBytes(payload)
//
//        File(vaultDir, "valid.md").writeText("Small note containing needle for verification.")
//
//        noteIndex.refresh()
//
//        val hits = searcher.search("needle")
//        assertEquals(listOf(NotePath("valid.md")), hits.map { it.id.path })
//        assertTrue(hits.single().body.any { "needle" in it.text })
//    }
//}

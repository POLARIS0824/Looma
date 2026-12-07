//package com.example.looma.feature.search.ui
//
//import android.app.Application
//import android.content.Context
//import android.os.Environment
//import android.os.Process
//import androidx.room.Room
//import androidx.test.core.app.ApplicationProvider
//import com.example.looma.core.index.IndexStore
//import com.example.looma.core.index.NoteEntry
//import com.example.looma.core.index.NoteIndex
//import com.example.looma.core.index.db.IndexDatabase
//import com.example.looma.core.model.FolderPath
//import com.example.looma.core.note.NoteFiles
//import com.example.looma.core.note.NoteStore
//import com.example.looma.core.note.NoteWriteMode
//import com.example.looma.core.vault.VaultRepository
//import com.example.looma.core.vault.VaultStorageAccess
//import com.example.looma.feature.search.api.SemanticResult
//import com.example.looma.feature.search.data.KeywordSearcher
//import com.example.looma.feature.search.data.SearchDatabase
//import com.example.looma.feature.search.data.SearchHistoryRepository
//import com.example.looma.feature.search.data.semantic.SemanticSearchPort
//import com.example.looma.feature.search.data.semantic.SemanticWorkState
//import com.example.looma.feature.search.ui.home.HomeSearchUiState
//import com.example.looma.feature.search.ui.home.HomeSearchViewModel
//import com.example.looma.feature.search.ui.home.SemanticMode
//import java.io.File
//import java.util.UUID
//import kotlinx.coroutines.CoroutineScope
//import kotlinx.coroutines.Dispatchers
//import kotlinx.coroutines.ExperimentalCoroutinesApi
//import kotlinx.coroutines.SupervisorJob
//import kotlinx.coroutines.cancel
//import kotlinx.coroutines.flow.Flow
//import kotlinx.coroutines.flow.MutableStateFlow
//import kotlinx.coroutines.launch
//import kotlinx.coroutines.runBlocking
//import kotlinx.coroutines.test.StandardTestDispatcher
//import kotlinx.coroutines.test.TestDispatcher
//import kotlinx.coroutines.test.resetMain
//import kotlinx.coroutines.test.setMain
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
//@OptIn(ExperimentalCoroutinesApi::class)
//@RunWith(RobolectricTestRunner::class)
//@Config(sdk = [29])
//class HomeSearchViewModelTest {
//    private lateinit var mainDispatcher: TestDispatcher
//    private lateinit var app: Application
//    private lateinit var context: Context
//    private lateinit var indexDb: IndexDatabase
//    private lateinit var searchDb: SearchDatabase
//    private lateinit var scope: CoroutineScope
//    private lateinit var vaultDir: File
//    private lateinit var vaults: VaultRepository
//    private lateinit var noteStore: NoteStore
//    private lateinit var noteIndex: NoteIndex
//    private lateinit var keywordSearcher: KeywordSearcher
//    private lateinit var history: SearchHistoryRepository
//    private lateinit var semantic: FakeSemanticSearchPort
//
//    @Before
//    fun setUp() {
//        mainDispatcher = StandardTestDispatcher()
//        Dispatchers.setMain(mainDispatcher)
//        app = ApplicationProvider.getApplicationContext()
//        context = app
//        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
//        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
//        indexDb = Room.inMemoryDatabaseBuilder(context, IndexDatabase::class.java)
//            .allowMainThreadQueries()
//            .build()
//        searchDb = Room.inMemoryDatabaseBuilder(context, SearchDatabase::class.java)
//            .allowMainThreadQueries()
//            .build()
//        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
//        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-search-${UUID.randomUUID()}").apply {
//            mkdirs()
//        }
//        val storage = VaultStorageAccess(context)
//        vaults = VaultRepository(context, storage, scope)
//        runBlocking {
//            assertNull(vaults.connect(vaultDir))
//        }
//        val files = NoteFiles()
//        val indexStore = IndexStore(indexDb, files)
//        noteStore = NoteStore(vaults, indexStore)
//        noteIndex = NoteIndex(indexStore, files, vaults, noteStore, scope)
//        keywordSearcher = KeywordSearcher(vaults, noteIndex, files)
//        history = SearchHistoryRepository(vaults, searchDb.history())
//        semantic = FakeSemanticSearchPort(supported = Process.is64Bit())
//    }
//
//    @After
//    fun tearDown() {
//        scope.cancel()
//        searchDb.close()
//        indexDb.close()
//        vaultDir.deleteRecursively()
//        Dispatchers.resetMain()
//    }
//
//    private fun withViewModel(block: (HomeSearchViewModel) -> Unit) {
//        val vm = HomeSearchViewModel(vaults, noteIndex, keywordSearcher, semantic, history)
//        val collector = scope.launch { vm.uiState.collect {} }
//        try {
//            block(vm)
//        } finally {
//            collector.cancel()
//        }
//    }
//
//    private fun awaitState(
//        vm: HomeSearchViewModel,
//        timeoutMs: Long = 5_000L,
//        predicate: (HomeSearchUiState) -> Boolean,
//    ): HomeSearchUiState {
//        val deadline = System.currentTimeMillis() + timeoutMs
//        while (System.currentTimeMillis() < deadline) {
//            mainDispatcher.scheduler.runCurrent()
//            val current = vm.uiState.value
//            if (predicate(current)) return current
//            Thread.sleep(10)
//        }
//        mainDispatcher.scheduler.runCurrent()
//        val current = vm.uiState.value
//        assertTrue("Timed out waiting for state, last=$current", predicate(current))
//        return current
//    }
//
//    @Test
//    fun onOpenedLoadsRecentSearchesAndVaultName() {
//        runBlocking {
//            history.record("first query")
//            Thread.sleep(2)
//            history.record("second query")
//        }
//
//        withViewModel { vm ->
//            vm.onOpened()
//            val opened = awaitState(vm) {
//                it.vaultName == vaultDir.name && it.recentSearches == listOf("second query", "first query")
//            }
//            assertEquals(vaultDir.name, opened.vaultName)
//            assertEquals(listOf("second query", "first query"), opened.recentSearches)
//        }
//    }
//
//    @Test
//    fun setQueryDebounces180msAndReturnsMatchingSearchResults() {
//        val matchingNote = runBlocking {
//            val created = noteStore.create(
//                title = "Kotlin Guide",
//                folder = FolderPath.Root,
//                content = "---\ntags: [kotlin]\n---\nStructured coroutines simplify async code.",
//            )
//            noteStore.create(
//                title = "Cooking",
//                folder = FolderPath.Root,
//                content = "Boil water and add pasta.",
//            )
//            noteIndex.refresh()
//            created
//        }
//
//        withViewModel { vm ->
//            vm.onOpened()
//            awaitState(vm) { it.vaultName == vaultDir.name }
//
//            vm.setQuery("coroutines")
//            mainDispatcher.scheduler.advanceTimeBy(179)
//            mainDispatcher.scheduler.runCurrent()
//            assertTrue(vm.uiState.value.results.isEmpty())
//            assertTrue(vm.uiState.value.isSearching)
//
//            mainDispatcher.scheduler.advanceTimeBy(1)
//            val found = awaitState(vm) { !it.isSearching && it.results.isNotEmpty() }
//            assertEquals(1, found.results.size)
//            val hit = found.results.single()
//            assertEquals(matchingNote.id, hit.id)
//            assertEquals("Kotlin Guide", hit.title)
//            assertEquals(matchingNote.id.path, hit.path)
//            assertTrue(hit.tags.contains("kotlin"))
//            assertTrue(hit.matches.isNotEmpty())
//        }
//    }
//
//    @Test
//    fun clearingQueryClearsResultsImmediately() {
//        runBlocking {
//            noteStore.create("Alpha", FolderPath.Root, "Unique needle inside body")
//            noteIndex.refresh()
//        }
//
//        withViewModel { vm ->
//            vm.onOpened()
//            vm.setQuery("needle")
//            mainDispatcher.scheduler.advanceTimeBy(180)
//            awaitState(vm) { !it.isSearching && it.results.size == 1 }
//
//            vm.setQuery("")
//            mainDispatcher.scheduler.runCurrent()
//            val cleared = vm.uiState.value
//            assertEquals("", cleared.query)
//            assertTrue(cleared.results.isEmpty())
//            assertFalse(cleared.isSearching)
//        }
//    }
//
//    @Test
//    fun recordSavesQueryToHistoryAndUpdatesRecentSearches() {
//        withViewModel { vm ->
//            vm.onOpened()
//            awaitState(vm) { it.vaultName == vaultDir.name }
//
//            vm.setQuery("   ")
//            vm.record()
//            mainDispatcher.scheduler.runCurrent()
//            assertTrue(vm.uiState.value.recentSearches.isEmpty())
//
//            vm.setQuery("  Architecture Notes  ")
//            vm.record()
//            val updated = awaitState(vm) { it.recentSearches == listOf("Architecture Notes") }
//            assertEquals(listOf("Architecture Notes"), updated.recentSearches)
//        }
//    }
//
//    @Test
//    fun setSemanticTrueWhenModelMissingTransitionsToNeedsModelOrUnsupported() {
//        val expected = if (semantic.supported) SemanticMode.NeedsModel else SemanticMode.Unsupported
//
//        withViewModel { vm ->
//            vm.onOpened()
//            vm.setSemantic(true)
//            val enabled = awaitState(vm) { it.semantic == expected }
//            assertEquals(expected, enabled.semantic)
//
//            vm.setSemantic(false)
//            val disabled = awaitState(vm) { it.semantic == SemanticMode.Off }
//            assertEquals(SemanticMode.Off, disabled.semantic)
//            assertTrue(semantic.releaseCount > 0)
//        }
//    }
//
//    @Test
//    fun updatingNoteViaNoteStoreRefreshesNoteIndexAndUpdatesSearchResultsAutomatically() {
//        val draft = runBlocking {
//            val created = noteStore.create("Draft", FolderPath.Root, "Initial placeholder body")
//            noteIndex.refresh()
//            created
//        }
//
//        withViewModel { vm ->
//            vm.onOpened()
//            vm.setQuery("quantum")
//            mainDispatcher.scheduler.advanceTimeBy(180)
//            awaitState(vm) { !it.isSearching && it.results.isEmpty() }
//
//            runBlocking {
//                noteStore.save(
//                    id = draft.id,
//                    content = "Updated body now discusses quantum mechanics.",
//                    mode = NoteWriteMode.Checked(draft.revision),
//                )
//            }
//
//            val refreshed = awaitState(vm) { !it.isSearching && it.results.any { r -> r.id == draft.id } }
//            assertEquals(listOf(draft.id), refreshed.results.map { it.id })
//        }
//    }
//
//    @Test
//    fun onClosedClearsQueryAndReleasesSemanticModel() {
//        runBlocking {
//            noteStore.create("Alpha", FolderPath.Root, "Searchable content")
//            noteIndex.refresh()
//        }
//
//        withViewModel { vm ->
//            vm.onOpened()
//            vm.setQuery("Searchable")
//            mainDispatcher.scheduler.advanceTimeBy(180)
//            awaitState(vm) { !it.isSearching && it.results.size == 1 }
//
//            val releasesBefore = semantic.releaseCount
//            vm.onClosed()
//            val closed = awaitState(vm) { it.query.isEmpty() && it.results.isEmpty() && semantic.releaseCount > releasesBefore }
//            assertEquals("", closed.query)
//            assertTrue(closed.results.isEmpty())
//            assertTrue(semantic.releaseCount > releasesBefore)
//        }
//    }
//
//    private class FakeSemanticSearchPort(
//        override val supported: Boolean,
//        modelState: SemanticWorkState = SemanticWorkState.Idle,
//        indexState: SemanticWorkState = SemanticWorkState.Idle,
//        hasIndex: Boolean = false,
//    ) : SemanticSearchPort {
//        override val modelState: Flow<SemanticWorkState> = MutableStateFlow(modelState)
//        override val indexState: Flow<SemanticWorkState> = MutableStateFlow(indexState)
//        override val hasIndex: Flow<Boolean> = MutableStateFlow(hasIndex)
//        var releaseCount: Int = 0
//            private set
//
//        override suspend fun search(query: String, candidates: List<NoteEntry>): List<SemanticResult> = emptyList()
//
//        override suspend fun releaseModel() {
//            releaseCount += 1
//        }
//    }
//}

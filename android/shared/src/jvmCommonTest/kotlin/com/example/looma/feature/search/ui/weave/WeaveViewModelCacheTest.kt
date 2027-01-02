package com.example.looma.feature.search.ui.weave

import com.example.looma.core.index.IndexChange
import com.example.looma.core.index.IndexDelta
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.IndexedListingNote
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.model.wiki.WikiNote
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.LinkHint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.note.api.NoteInsertion
import com.example.looma.feature.note.api.NoteSnapshot
import com.example.looma.feature.note.api.NoteWeaveHost
import com.example.looma.feature.note.api.WeaveResult
import com.example.looma.feature.search.data.WeaveFeedbackDao
import com.example.looma.feature.search.data.WeaveFeedbackEntity
import com.example.looma.feature.search.data.WeaveFeedbackRow
import com.example.looma.feature.search.data.semantic.SemanticSearchPort
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import com.example.looma.feature.search.data.weave.WeaveFeedbackState
import com.example.looma.feature.search.data.weave.WeaveFeedbackStore
import com.example.looma.feature.search.domain.SemanticResult
import com.example.looma.feature.search.domain.WeaveSemanticStatus
import com.example.looma.feature.search.domain.computeWeaveSuggestions
import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WeaveViewModelCacheTest {
    private val vaultId = VaultId("vault-vm")
    private val vault = Vault(vaultId, "/tmp/looma-vm-test")
    private val sourceId = NoteId(vaultId, NotePath("Source.md"))
    private val targetA = NoteId(vaultId, NotePath("Alpha.md"))
    private val targetB = NoteId(vaultId, NotePath("Beta.md"))

    private lateinit var scope: CoroutineScope
    private lateinit var store: FakeIndexStore
    private lateinit var noteIndex: NoteIndex
    private lateinit var dao: FakeWeaveFeedbackDao
    private lateinit var feedback: WeaveFeedbackStore
    private lateinit var semantic: FakeSemanticPort
    private lateinit var host: FakeNoteWeaveHost

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val entries = listOf(
            entry(sourceId, "Source", tags = setOf("kmp"), snippet = "Source body"),
            entry(targetA, "Alpha", tags = setOf("kmp"), snippet = "Alpha notes"),
            entry(targetB, "Beta", tags = setOf("kmp"), snippet = "Beta notes"),
        )
        store = FakeIndexStore(vault, entries)
        val vaults = object : VaultProvider {
            override suspend fun requireCurrentVault(): Vault = vault
        }
        noteIndex = NoteIndex(store, NoteFiles(), vaults, NoteStore(vaults, store), scope)
        dao = FakeWeaveFeedbackDao()
        feedback = WeaveFeedbackStore(dao)
        semantic = FakeSemanticPort(
            hits = listOf(
                SemanticResult(
                    id = targetA,
                    anchor = PassageAnchor("r1", 0, 5),
                    section = "Intro",
                    excerpt = "Alpha semantic",
                    similarity = 0.85,
                ),
            ),
        )
        host = FakeNoteWeaveHost(
            currentNoteId = sourceId,
            currentSnapshot = NoteSnapshot(
                content = "# Source\nMentioning Alpha and Beta.",
                draftVersion = 1L,
                epoch = 1L,
                noteId = sourceId,
            ),
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun reopenOnUnchangedNoteReusesCachedPoolWithZeroSearchAndComputeCalls() = runBlocking {
        val computeCalls = AtomicInteger(0)
        val vm = createViewModel(computeCalls)

        vm.open(host)
        vm.joinLoadJob()
        assertEquals(1, computeCalls.get())
        assertEquals(1, semantic.searchCalls.get())
        val firstReady = vm.uiState.value.sheet as WeaveSheetState.Ready
        assertEquals(2, firstReady.suggestions.items.size)

        // Open Preview, dismiss, then reopen unchanged -> should hit cache, reset to Ready, and never show Loading.
        vm.openPreview(firstReady.suggestions.items.first())
        assertTrue(vm.uiState.value.sheet is WeaveSheetState.Preview)
        vm.dismiss()

        val observedSheets = mutableListOf<WeaveSheetState>()
        val collector = launch(Dispatchers.Unconfined) {
            vm.uiState.collect { observedSheets += it.sheet }
        }
        vm.open(host)
        vm.joinLoadJob()
        collector.cancel()

        assertEquals(1, computeCalls.get())
        assertEquals(1, semantic.searchCalls.get())
        assertTrue(vm.uiState.value.visible)
        assertTrue(vm.uiState.value.sheet is WeaveSheetState.Ready)
        assertFalse(
            "Cache hit reopen must not flash Loading state",
            observedSheets.any { it is WeaveSheetState.Loading },
        )
    }

    @Test
    fun inViewModelFeedbackAndFilterMutationsKeepCacheValidOnReopen() = runBlocking {
        val computeCalls = AtomicInteger(0)
        val vm = createViewModel(computeCalls)

        vm.open(host)
        vm.joinLoadJob()
        assertEquals(1, computeCalls.get())

        vm.togglePin(targetB)
        awaitCondition {
            val ready = vm.uiState.value.sheet as? WeaveSheetState.Ready
            ready?.suggestions?.items?.any { it.targetId == targetB && it.pinned } == true
        }
        vm.hide(targetA)
        awaitCondition {
            val ready = vm.uiState.value.sheet as? WeaveSheetState.Ready
            ready?.suggestions?.items?.map { it.targetId } == listOf(targetB) &&
                ready.suggestions.items.first().pinned
        }
        vm.toggleExcludeLinked()

        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()

        assertEquals(1, computeCalls.get())
        assertEquals(1, semantic.searchCalls.get())
        val ready = vm.uiState.value.sheet as WeaveSheetState.Ready
        assertEquals(listOf(targetB), ready.suggestions.items.map { it.targetId })
        assertTrue(ready.suggestions.items.first().pinned)
    }

    @Test
    fun cacheInvalidatesOnDraftVersionEpochListingVersionSemanticStateAndExternalFeedback() = runBlocking {
        val computeCalls = AtomicInteger(0)
        val vm = createViewModel(computeCalls)

        vm.open(host)
        vm.joinLoadJob()
        assertEquals(1, computeCalls.get())
        assertEquals(1, semantic.searchCalls.get())

        // 1. draftVersion change
        host.currentSnapshot = host.currentSnapshot.copy(draftVersion = 2L)
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(2, computeCalls.get())
        assertEquals(2, semantic.searchCalls.get())

        // 2. epoch change
        host.currentSnapshot = host.currentSnapshot.copy(epoch = 2L)
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(3, computeCalls.get())
        assertEquals(3, semantic.searchCalls.get())

        // 3. NoteListing.version change
        store.emitVersionBump(2L)
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(4, computeCalls.get())
        assertEquals(4, semantic.searchCalls.get())

        // 4. Semantic indexState change
        semantic.indexStateFlow.value = SemanticWorkState.Running(1, 2)
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(5, computeCalls.get())
        assertEquals(5, semantic.searchCalls.get())

        // 5. Semantic modelState change
        semantic.modelStateFlow.value = SemanticWorkState.Partial
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(6, computeCalls.get())
        assertEquals(6, semantic.searchCalls.get())

        // 6. Semantic hasIndex change
        semantic.hasIndexFlow.value = false
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(7, computeCalls.get())
        assertEquals(7, semantic.searchCalls.get())

        // 7. Semantic supported change
        semantic.supportedFlag = false
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(8, computeCalls.get())
        assertEquals(7, semantic.searchCalls.get()) // semantic.search skipped when unsupported

        // 8. External feedback mutation outside ViewModel
        feedback.hide(sourceId, targetA.path)
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(9, computeCalls.get())
        val readyAfterExternalFeedback = vm.uiState.value.sheet as WeaveSheetState.Ready
        assertEquals(listOf(targetB), readyAfterExternalFeedback.suggestions.items.map { it.targetId })
    }

    @Test
    fun doesNotReuseCacheAfterFailedSemanticStatusOrFatalErrorAndRefreshAlwaysRecomputes() = runBlocking {
        val computeCalls = AtomicInteger(0)
        val vm = createViewModel(computeCalls)

        // Semantic search fails -> semanticStatus == Failed -> must NOT reuse cached pool on reopen
        semantic.throwOnSearch = IOException("boom")
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(1, computeCalls.get())
        val failedSemanticReady = vm.uiState.value.sheet as WeaveSheetState.Ready
        assertEquals(WeaveSemanticStatus.Failed, failedSemanticReady.suggestions.semanticStatus)

        semantic.throwOnSearch = null
        vm.dismiss()
        vm.open(host)
        vm.joinLoadJob()
        assertEquals(2, computeCalls.get())
        val recoveredReady = vm.uiState.value.sheet as WeaveSheetState.Ready
        assertEquals(WeaveSemanticStatus.Ready, recoveredReady.suggestions.semanticStatus)

        // Unconditional refresh recomputes even though nothing changed
        vm.refresh(host)
        vm.joinLoadJob()
        assertEquals(3, computeCalls.get())
        assertEquals(3, semantic.searchCalls.get())

        // Fatal exception during refresh clears cache so next open recomputes
        var shouldThrowFatal = true
        val fatalComputeCalls = AtomicInteger(0)
        val vmWithFatal = WeaveViewModel(
            noteId = sourceId,
            semantic = semantic,
            feedback = feedback,
            noteIndex = noteIndex,
            computeSuggestions = { id, content, sem, idx ->
                fatalComputeCalls.incrementAndGet()
                if (shouldThrowFatal) throw IllegalStateException("fatal")
                computeWeaveSuggestions(id, content, sem, idx)
            },
        )
        vmWithFatal.open(host)
        vmWithFatal.joinLoadJob()
        assertEquals(WeaveSheetState.Failed, vmWithFatal.uiState.value.sheet)
        assertEquals(1, fatalComputeCalls.get())

        shouldThrowFatal = false
        vmWithFatal.open(host)
        vmWithFatal.joinLoadJob()
        assertTrue(vmWithFatal.uiState.value.sheet is WeaveSheetState.Ready)
        assertEquals(2, fatalComputeCalls.get())
    }

    private fun createViewModel(computeCalls: AtomicInteger): WeaveViewModel = WeaveViewModel(
        noteId = sourceId,
        semantic = semantic,
        feedback = feedback,
        noteIndex = noteIndex,
        computeSuggestions = { id, content, sem, idx ->
            computeCalls.incrementAndGet()
            computeWeaveSuggestions(id, content, sem, idx)
        },
    )

    private fun awaitCondition(timeoutMs: Long = 2_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() >= deadline) {
                throw AssertionError("Condition was not satisfied within ${timeoutMs}ms")
            }
            Thread.sleep(10)
        }
    }

    private fun entry(id: NoteId, title: String, tags: Set<String>, snippet: String) = NoteEntry(
        id = id,
        title = title,
        modifiedAt = Instant.ofEpochSecond(1_700_000_000L),
        tags = tags,
        coverPath = null,
        markdownSnippet = snippet,
    )

    private class FakeNoteWeaveHost(
        override val currentNoteId: NoteId,
        var currentSnapshot: NoteSnapshot,
    ) : NoteWeaveHost {
        override fun snapshot(): NoteSnapshot = currentSnapshot
        override suspend fun commit(base: NoteSnapshot, insertion: NoteInsertion): WeaveResult = WeaveResult.Applied
    }

    private class FakeSemanticPort(
        private val hits: List<SemanticResult>,
    ) : SemanticSearchPort {
        var supportedFlag: Boolean = true
        var throwOnSearch: Exception? = null
        val searchCalls = AtomicInteger(0)
        val modelStateFlow = MutableStateFlow<SemanticWorkState>(SemanticWorkState.Ready)
        val indexStateFlow = MutableStateFlow<SemanticWorkState>(SemanticWorkState.Ready)
        val hasIndexFlow = MutableStateFlow(true)

        override val supported: Boolean get() = supportedFlag
        override val modelState: Flow<SemanticWorkState> = modelStateFlow
        override val indexState: Flow<SemanticWorkState> = indexStateFlow
        override val hasIndex: Flow<Boolean> = hasIndexFlow

        override suspend fun search(
            query: String,
            candidates: List<NoteEntry>,
            limit: Int,
        ): List<SemanticResult> {
            searchCalls.incrementAndGet()
            throwOnSearch?.let { throw it }
            return hits.take(limit)
        }

        override suspend fun releaseModel() = Unit
    }

    private class FakeIndexStore(
        private val vault: Vault,
        private val entries: List<NoteEntry>,
    ) : IndexStorePort {
        private val _changes = MutableSharedFlow<IndexChange>(extraBufferCapacity = 8)
        override val changes: SharedFlow<IndexChange> = _changes
        private var currentVersion = 1L

        fun emitVersionBump(newVersion: Long) {
            currentVersion = newVersion
            _changes.tryEmit(
                IndexChange.Updated(
                    vault = vault,
                    upserts = emptyList(),
                    removed = emptyList(),
                    version = newVersion,
                ),
            )
        }

        override suspend fun loadListing(vaultId: VaultId): List<IndexedListingNote> =
            entries.map { IndexedListingNote(it, FileFingerprint(100L, 1_700_000_000_000L)) }

        override suspend fun version(vaultId: VaultId): Long = currentVersion

        override suspend fun applyIfVersion(vault: Vault, delta: IndexDelta, expectedVersion: Long): Boolean = true

        override suspend fun wikiContext(id: NoteId): WikiContext =
            WikiGraph(entries.map { WikiNote(it.id, it.title) }, emptyMap()).context(id)

        override suspend fun apply(change: NoteChange) = Unit

        override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
    }

    private class FakeWeaveFeedbackDao : WeaveFeedbackDao {
        private val rows = LinkedHashMap<Triple<String, String, String>, String>()

        override suspend fun entriesFor(vaultId: String, sourcePath: String): List<WeaveFeedbackRow> =
            synchronized(rows) {
                rows.entries
                    .filter { it.key.first == vaultId && it.key.second == sourcePath }
                    .map { WeaveFeedbackRow(it.key.third, it.value) }
            }

        override suspend fun stateOf(vaultId: String, sourcePath: String, targetPath: String): String? =
            synchronized(rows) { rows[Triple(vaultId, sourcePath, targetPath)] }

        override suspend fun upsert(entry: WeaveFeedbackEntity) {
            synchronized(rows) {
                rows[Triple(entry.vaultId, entry.sourcePath, entry.targetPath)] = entry.state
            }
        }

        override suspend fun delete(vaultId: String, sourcePath: String, targetPath: String) {
            synchronized(rows) {
                rows.remove(Triple(vaultId, sourcePath, targetPath))
            }
        }

        override suspend fun deleteByState(vaultId: String, sourcePath: String, state: String): Int =
            synchronized(rows) {
                val toRemove = rows.entries
                    .filter { it.key.first == vaultId && it.key.second == sourcePath && it.value == state }
                    .map { it.key }
                toRemove.forEach { rows.remove(it) }
                toRemove.size
            }
    }
}

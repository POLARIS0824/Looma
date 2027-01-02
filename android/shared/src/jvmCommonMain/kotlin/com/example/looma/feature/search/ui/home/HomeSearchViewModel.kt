package com.example.looma.feature.search.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.NoteSort
import com.example.looma.core.index.sortedByNote
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.search.domain.SearchMatch
import com.example.looma.feature.search.data.KeywordReconcileMode
import com.example.looma.feature.search.data.KeywordSearcher
import com.example.looma.feature.search.data.SearchHistoryRepository
import com.example.looma.feature.search.data.semantic.SemanticIndexMissingException
import com.example.looma.feature.search.data.semantic.SemanticModelMissingException
import com.example.looma.feature.search.data.semantic.SemanticSearchPort
import com.example.looma.feature.search.data.semantic.SemanticWorkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeSearchViewModel(
    private val vaults: VaultRepository,
    private val noteIndex: NoteIndex,
    private val keywordSearcher: KeywordSearcher,
    private val semantic: SemanticSearchPort,
    private val history: SearchHistoryRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(HomeSearchUiState())
    val uiState: StateFlow<HomeSearchUiState> = _uiState.asStateFlow()

    private var sort: NoteSort = NoteSort.LAST_MODIFIED
    private var opened: Boolean = false
    private var searchJob: Job? = null
    private var reconcileJob: Job? = null
    private var semanticAvailabilityJob: Job? = null

    init {
        viewModelScope.launch {
            vaults.currentVault.collect { vault ->
                _uiState.update { it.copy(vaultName = vault?.name.orEmpty()) }
            }
        }
        viewModelScope.launch {
            noteIndex.listing.drop(1).collect { listing ->
                if (listing != null && opened && _uiState.value.query.isNotBlank()) {
                    scheduleSearch(_uiState.value.query, debounce = false)
                }
            }
        }
    }

    fun onOpened() {
        opened = true
        reconcileJob?.cancel()
        reconcileJob = viewModelScope.launch {
            try {
                val candidates = loadCandidates()
                if (candidates.isNotEmpty()) {
                    keywordSearcher.reconcile(candidates)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        viewModelScope.launch {
            val name = try {
                vaults.currentVault.first()?.name.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }
            if (name.isNotEmpty()) {
                _uiState.update { it.copy(vaultName = name) }
            }
            loadRecentSearches()
        }
    }

    fun onClosed() {
        opened = false
        searchJob?.cancel()
        reconcileJob?.cancel()
        semanticAvailabilityJob?.cancel()
        _uiState.update {
            it.copy(
                query = "",
                results = emptyList(),
                isSearching = false,
                semantic = SemanticMode.Off,
            )
        }
        unloadSemanticModel()
    }

    fun setQuery(value: String) {
        if (_uiState.value.query == value) return
        _uiState.update {
            it.copy(
                query = value,
                results = emptyList(),
                isSearching = false,
                semantic = if (it.semantic == SemanticMode.SearchFailed) SemanticMode.Ready else it.semantic,
            )
        }
        scheduleSearch(value, debounce = true)
    }

    fun setSort(value: NoteSort) {
        if (sort == value) return
        sort = value
        val current = _uiState.value
        if (current.semantic == SemanticMode.Off && current.results.isNotEmpty()) {
            _uiState.update { it.copy(results = it.results.sortedByNote(value) { r -> r.note }) }
        }
    }

    fun record() {
        val query = _uiState.value.query
        if (query.isBlank()) return
        viewModelScope.launch {
            try {
                history.record(query)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            loadRecentSearches()
        }
    }

    fun setSemantic(enabled: Boolean) {
        semanticAvailabilityJob?.cancel()
        if (!enabled) {
            selectSemanticMode(SemanticMode.Off, debounce = false)
            unloadSemanticModel()
        } else if (!semantic.supported) {
            selectSemanticMode(SemanticMode.Unsupported, debounce = false)
        } else {
            startSemanticAvailabilityObserver()
        }
    }

    fun retrySemantic() {
        val current = _uiState.value
        if (current.semantic == SemanticMode.SearchFailed && current.query.isNotBlank()) {
            _uiState.update { it.copy(semantic = SemanticMode.Ready) }
            scheduleSearch(current.query, debounce = false)
        }
    }

    private fun startSemanticAvailabilityObserver() {
        semanticAvailabilityJob?.cancel()
        _uiState.update {
            it.copy(
                semantic = SemanticMode.Checking,
                results = emptyList(),
                isSearching = false,
            )
        }
        semanticAvailabilityJob = viewModelScope.launch {
            var previousAvailability: SemanticMode? = null
            var wasIndexReady = false
            combine(
                semantic.modelState,
                semantic.hasIndex,
                semantic.indexState,
            ) { model, hasIndex, indexState ->
                val availability = semanticAvailability(model, hasIndex)
                val status = if (availability != SemanticMode.Ready) {
                    availability
                } else {
                    when (indexState) {
                        SemanticWorkState.Queued, is SemanticWorkState.Running -> SemanticMode.Updating
                        SemanticWorkState.Ready -> SemanticMode.Ready
                        else -> SemanticMode.Partial
                    }
                }
                status to (indexState == SemanticWorkState.Ready)
            }.distinctUntilChanged().collect { (availability, isIndexReady) ->
                val finishedIndexing = availability == SemanticMode.Ready && isIndexReady && !wasIndexReady
                if (availability != previousAvailability || finishedIndexing) {
                    selectSemanticMode(availability, debounce = false)
                }
                previousAvailability = availability
                wasIndexReady = isIndexReady
            }
        }
    }

    private fun selectSemanticMode(mode: SemanticMode, debounce: Boolean) {
        _uiState.update {
            it.copy(
                semantic = mode,
                results = emptyList(),
                isSearching = false,
            )
        }
        scheduleSearch(_uiState.value.query, debounce = debounce)
    }

    private fun scheduleSearch(
        value: String,
        debounce: Boolean,
    ) {
        searchJob?.cancel()
        val keyword = value.trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(results = emptyList(), isSearching = false) }
            return
        }
        val mode = _uiState.value.semantic
        if (mode != SemanticMode.Off) {
            if (mode.showsResults) scheduleSemanticSearch(value, keyword, mode, debounce)
            return
        }
        _uiState.update { it.copy(isSearching = true) }
        searchJob = viewModelScope.launch {
            if (debounce) delay(SEARCH_DEBOUNCE_MS)
            val currentSort = sort
            val results = try {
                val candidates = loadCandidates()
                if (candidates.isEmpty()) {
                    emptyList()
                } else {
                    val hits = keywordSearcher.search(
                        query = keyword,
                        candidates = candidates,
                        reconcileMode = KeywordReconcileMode.IF_UNRECONCILED,
                    )
                    withContext(Dispatchers.Default) {
                        val byId = candidates.associateBy { it.id }
                        hits.mapNotNull { hit ->
                            val note = byId[hit.id] ?: return@mapNotNull null
                            HomeSearchResult(
                                note = note,
                                titleMatch = hit.title,
                                tagMatches = hit.tags,
                                matches = hit.body,
                            )
                        }.sortedByNote(currentSort) { it.note }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            _uiState.update { current ->
                if (current.query != value || current.semantic != SemanticMode.Off) {
                    current
                } else {
                    val ordered = if (currentSort == sort) results else results.sortedByNote(sort) { it.note }
                    current.copy(results = ordered, isSearching = false)
                }
            }
        }
    }

    private fun scheduleSemanticSearch(
        value: String,
        keyword: String,
        mode: SemanticMode,
        debounce: Boolean,
    ) {
        _uiState.update { it.copy(isSearching = true) }
        searchJob = viewModelScope.launch {
            if (debounce) delay(SEARCH_DEBOUNCE_MS)
            val (results, status) = try {
                val candidates = loadCandidates()
                val byId = candidates.associateBy { it.id }
                semantic.search(keyword, candidates).mapNotNull { hit ->
                    val note = byId[hit.id] ?: return@mapNotNull null
                    HomeSearchResult(
                        note = note,
                        titleMatch = null,
                        tagMatches = emptyList(),
                        matches = listOf(SearchMatch(hit.excerpt, emptyList())),
                        passage = hit.anchor,
                        section = hit.section,
                    )
                } to mode
            } catch (e: CancellationException) {
                throw e
            } catch (_: SemanticModelMissingException) {
                emptyList<HomeSearchResult>() to SemanticMode.NeedsModel
            } catch (_: SemanticIndexMissingException) {
                emptyList<HomeSearchResult>() to SemanticMode.NeedsIndex
            } catch (_: Exception) {
                emptyList<HomeSearchResult>() to SemanticMode.SearchFailed
            } catch (_: LinkageError) {
                emptyList<HomeSearchResult>() to SemanticMode.Unsupported
            }
            _uiState.update { current ->
                if (current.query == value && current.semantic.showsResults) {
                    current.copy(results = results, semantic = status, isSearching = false)
                } else {
                    current
                }
            }
        }
    }

    private suspend fun loadCandidates(): List<NoteEntry> =
        noteIndex.listing.value?.items ?: noteIndex.loadCached()?.items.orEmpty()

    private suspend fun loadRecentSearches() {
        val recent = try {
            history.recent()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        _uiState.update { it.copy(recentSearches = recent) }
    }

    private fun unloadSemanticModel() {
        viewModelScope.launch {
            try {
                semantic.releaseModel()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun semanticAvailability(
        model: SemanticWorkState,
        hasIndex: Boolean,
    ): SemanticMode = when {
        model != SemanticWorkState.Ready -> SemanticMode.NeedsModel
        !hasIndex -> SemanticMode.NeedsIndex
        else -> SemanticMode.Ready
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 180L

        fun factory(
            vaults: VaultRepository,
            noteIndex: NoteIndex,
            keywordSearcher: KeywordSearcher,
            semantic: SemanticSearchPort,
            history: SearchHistoryRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                HomeSearchViewModel(vaults, noteIndex, keywordSearcher, semantic, history)
            }
        }
    }
}

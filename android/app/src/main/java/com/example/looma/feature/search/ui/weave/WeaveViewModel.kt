package com.example.looma.feature.search.ui.weave

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.feature.note.api.NoteWeaveHost
import com.example.looma.feature.search.data.semantic.SemanticSearchPort
import com.example.looma.feature.search.data.weave.WeaveFeedbackState
import com.example.looma.feature.search.data.weave.WeaveFeedbackStore
import com.example.looma.feature.search.domain.WeaveSuggestion
import com.example.looma.feature.search.domain.WeaveSuggestionPool
import com.example.looma.feature.search.domain.WeaveSuggestions
import com.example.looma.feature.search.domain.applyWeaveInsertion
import com.example.looma.feature.search.domain.computeWeaveSuggestions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface WeaveSheetState {
    data object Loading : WeaveSheetState
    data class Ready(val suggestions: WeaveSuggestions, val actionError: Boolean = false) : WeaveSheetState
    data class Preview(
        val suggestions: WeaveSuggestions,
        val proposal: WeaveSuggestion,
        val applying: Boolean = false,
        val actionError: Boolean = false,
    ) : WeaveSheetState

    data object Failed : WeaveSheetState
}

@Immutable
internal data class WeaveUiState(
    val visible: Boolean = false,
    val sheet: WeaveSheetState = WeaveSheetState.Loading,
    val excludeLinked: Boolean = true,
    val allExpanded: Boolean = true,
    val expandedOverrides: Map<NoteId, Boolean> = emptyMap(),
    val copiedNotice: Boolean = false,
) {
    val applying: Boolean
        get() = (sheet as? WeaveSheetState.Preview)?.applying == true
}

internal class WeaveViewModel(
    private val noteId: NoteId,
    private val semantic: SemanticSearchPort,
    private val feedback: WeaveFeedbackStore,
    private val noteIndex: NoteIndex,
) : ViewModel() {
    private val _uiState = MutableStateFlow(WeaveUiState())
    val uiState: StateFlow<WeaveUiState> = _uiState.asStateFlow()

    private var cachedPool: WeaveSuggestionPool? = null
    private var pinnedPaths: Set<NotePath> = emptySet()
    private var hiddenPaths: Set<NotePath> = emptySet()
    private var loadJob: Job? = null

    fun open(host: NoteWeaveHost) {
        _uiState.update { it.copy(visible = true) }
        refresh(host)
    }

    fun dismiss() {
        if (_uiState.value.applying) return
        loadJob?.cancel()
        _uiState.update { it.copy(visible = false, copiedNotice = false) }
    }

    fun refresh(host: NoteWeaveHost) {
        loadJob?.cancel()
        _uiState.update { it.copy(sheet = WeaveSheetState.Loading, copiedNotice = false) }
        loadJob = viewModelScope.launch {
            try {
                val snapshot = host.snapshot()
                val feedbackMap = withContext(Dispatchers.IO) { feedback.feedbackFor(noteId) }
                val pool = computeWeaveSuggestions(
                    sourceId = noteId,
                    sourceContent = snapshot.content,
                    semantic = semantic,
                    noteIndex = noteIndex,
                )
                cachedPool = pool
                pinnedPaths = feedbackMap.filterValues { it == WeaveFeedbackState.Pinned }.keys
                hiddenPaths = feedbackMap.filterValues { it == WeaveFeedbackState.Hidden }.keys
                val suggestions = pool.filterAndRank(
                    pinnedPaths = pinnedPaths,
                    hiddenPaths = hiddenPaths,
                    excludeLinked = _uiState.value.excludeLinked,
                )
                _uiState.update { it.copy(sheet = WeaveSheetState.Ready(suggestions)) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _uiState.update { it.copy(sheet = WeaveSheetState.Failed) }
            }
        }
    }

    fun toggleExcludeLinked() {
        _uiState.update { it.copy(excludeLinked = !it.excludeLinked) }
        reapplyPool()
    }

    fun toggleAllExpanded() {
        _uiState.update { it.copy(allExpanded = !it.allExpanded, expandedOverrides = emptyMap()) }
    }

    fun toggleItemExpanded(targetId: NoteId) {
        _uiState.update { state ->
            val current = state.expandedOverrides[targetId] ?: state.allExpanded
            state.copy(expandedOverrides = state.expandedOverrides + (targetId to !current))
        }
    }

    fun markCopied() {
        _uiState.update { it.copy(copiedNotice = true) }
    }

    fun openPreview(proposal: WeaveSuggestion) {
        _uiState.update { state ->
            val ready = state.sheet as? WeaveSheetState.Ready ?: return@update state
            state.copy(sheet = WeaveSheetState.Preview(ready.suggestions, proposal))
        }
    }

    fun closePreview() {
        _uiState.update { state ->
            val preview = state.sheet as? WeaveSheetState.Preview ?: return@update state
            if (preview.applying) state else state.copy(sheet = WeaveSheetState.Ready(preview.suggestions))
        }
    }

    fun togglePin(targetId: NoteId) {
        runFeedbackMutation(
            persist = { feedback.togglePin(noteId, targetId.path) },
            applyLocal = { pinned ->
                if (pinned) {
                    pinnedPaths = pinnedPaths + targetId.path
                    hiddenPaths = hiddenPaths - targetId.path
                } else {
                    pinnedPaths = pinnedPaths - targetId.path
                }
            },
        )
    }

    fun hide(targetId: NoteId) {
        runFeedbackMutation(
            persist = { feedback.hide(noteId, targetId.path) },
            applyLocal = {
                hiddenPaths = hiddenPaths + targetId.path
                pinnedPaths = pinnedPaths - targetId.path
            },
        )
    }

    fun unhideAll() {
        runFeedbackMutation(
            persist = { feedback.unhideAll(noteId) },
            applyLocal = { hiddenPaths = emptySet() },
        )
    }

    fun confirmInsert(host: NoteWeaveHost) {
        val current = _uiState.value.sheet as? WeaveSheetState.Preview ?: return
        if (current.applying) return
        _uiState.update { it.copy(sheet = current.copy(applying = true, actionError = false)) }
        viewModelScope.launch {
            try {
                val applied = applyWeaveInsertion(host, noteIndex, current.proposal)
                if (applied) {
                    _uiState.update {
                        it.copy(
                            visible = false,
                            sheet = WeaveSheetState.Ready(current.suggestions),
                            copiedNotice = false,
                        )
                    }
                } else {
                    _uiState.update { state ->
                        val preview = state.sheet as? WeaveSheetState.Preview ?: return@update state
                        state.copy(sheet = preview.copy(applying = false, actionError = true))
                    }
                }
            } catch (cancel: CancellationException) {
                _uiState.update { state ->
                    val preview = state.sheet as? WeaveSheetState.Preview ?: return@update state
                    state.copy(sheet = preview.copy(applying = false))
                }
                throw cancel
            } catch (_: Exception) {
                _uiState.update { state ->
                    val preview = state.sheet as? WeaveSheetState.Preview ?: return@update state
                    state.copy(sheet = preview.copy(applying = false, actionError = true))
                }
            }
        }
    }

    private fun <T> runFeedbackMutation(
        persist: suspend () -> T,
        applyLocal: (T) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { persist() }
                applyLocal(result)
                reapplyPool()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _uiState.update { state ->
                    val ready = state.sheet as? WeaveSheetState.Ready ?: return@update state
                    state.copy(sheet = ready.copy(actionError = true))
                }
            }
        }
    }

    private fun reapplyPool() {
        val pool = cachedPool ?: return
        val suggestions = pool.filterAndRank(
            pinnedPaths = pinnedPaths,
            hiddenPaths = hiddenPaths,
            excludeLinked = _uiState.value.excludeLinked,
        )
        _uiState.update { state ->
            when (val sheet = state.sheet) {
                is WeaveSheetState.Ready -> state.copy(sheet = WeaveSheetState.Ready(suggestions))
                is WeaveSheetState.Preview -> state.copy(sheet = sheet.copy(suggestions = suggestions))
                else -> state
            }
        }
    }

    companion object {
        fun factory(
            noteId: NoteId,
            semantic: SemanticSearchPort,
            feedback: WeaveFeedbackStore,
            noteIndex: NoteIndex,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                WeaveViewModel(noteId, semantic, feedback, noteIndex)
            }
        }
    }
}

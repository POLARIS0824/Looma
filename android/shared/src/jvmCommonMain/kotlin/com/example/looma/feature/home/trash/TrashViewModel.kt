package com.example.looma.feature.home.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.model.NoteId
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.TrashedNote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TrashViewModel(
    private val notes: NoteStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(TrashUiState())
    val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null
    private var nextGeneration: Long = 0L

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, loadFailed = false) }
            try {
                val items = notes.trashed().map { it.toEntry() }
                _uiState.update { it.copy(items = items, isLoading = false, loadFailed = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(items = emptyList(), isLoading = false, loadFailed = true)
                }
            }
        }
    }

    fun restore(trashId: String) {
        runAction(TrashBusy.Row(trashId)) {
            try {
                val restoredId = notes.restoreTrashed(listOf(trashId)).restored.singleOrNull()
                if (restoredId != null) {
                    TrashActionResult(
                        message = TrashMessage(TrashNotice.Restored, undo = restoredId, generation = 0L),
                        itemsUpdate = { items -> items.filterNot { it.trashId == trashId } },
                    )
                } else {
                    TrashActionResult(TrashMessage(TrashNotice.RestoreFailed, generation = 0L))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashActionResult(TrashMessage(TrashNotice.RestoreFailed, generation = 0L))
            }
        }
    }

    fun undo(id: NoteId) {
        runAction(TrashBusy.Row(id.path.relativePath)) {
            try {
                val entry = notes.trash(id).toEntry()
                TrashActionResult(
                    message = TrashMessage(TrashNotice.Undone, generation = 0L),
                    itemsUpdate = { items ->
                        (listOf(entry) + items.filterNot { it.trashId == entry.trashId })
                            .sortedByDescending { it.deletedAt }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashActionResult(TrashMessage(TrashNotice.UndoFailed, generation = 0L))
            }
        }
    }

    fun askDelete(entry: TrashEntry) {
        _uiState.update { state ->
            if (state.busy == TrashBusy.None) {
                state.copy(confirm = TrashConfirm.DeleteOne(entry))
            } else {
                state
            }
        }
    }

    fun confirmDelete() {
        val entry = (_uiState.value.confirm as? TrashConfirm.DeleteOne)?.entry ?: return
        _uiState.update { it.copy(confirm = null) }
        runAction(TrashBusy.Row(entry.trashId)) {
            try {
                val outcome = notes.deleteTrashed(listOf(entry.trashId))
                if (outcome.succeeded > 0) {
                    TrashActionResult(
                        message = TrashMessage(TrashNotice.Deleted, generation = 0L),
                        itemsUpdate = { items -> items.filterNot { it.trashId == entry.trashId } },
                    )
                } else {
                    TrashActionResult(TrashMessage(TrashNotice.ActionFailed, generation = 0L))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashActionResult(TrashMessage(TrashNotice.ActionFailed, generation = 0L))
            }
        }
    }

    fun askEmpty() {
        _uiState.update { state ->
            if (state.canBulk) {
                state.copy(confirm = TrashConfirm.EmptyTrash)
            } else {
                state
            }
        }
    }

    fun confirmEmpty() {
        if (_uiState.value.confirm != TrashConfirm.EmptyTrash) return
        _uiState.update { it.copy(confirm = null) }
        val ids = _uiState.value.items.map { it.trashId }
        if (ids.isEmpty()) return
        runAction(TrashBusy.Bulk) {
            try {
                val outcome = notes.deleteTrashed(ids)
                TrashActionResult(TrashMessage(TrashNotice.Emptied(outcome), generation = 0L))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashActionResult(TrashMessage(TrashNotice.ActionFailed, generation = 0L))
            }
        }
    }

    fun dismissConfirm() {
        _uiState.update { it.copy(confirm = null) }
    }

    fun restoreAll() {
        val ids = _uiState.value.items.map { it.trashId }
        if (ids.isEmpty()) return
        runAction(TrashBusy.Bulk) {
            try {
                val result = notes.restoreTrashed(ids)
                TrashActionResult(TrashMessage(TrashNotice.RestoredAll(result.outcome), generation = 0L))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashActionResult(TrashMessage(TrashNotice.RestoreFailed, generation = 0L))
            }
        }
    }

    fun onMessageShown() {
        _uiState.update { it.copy(message = null) }
    }

    private fun runAction(
        busy: TrashBusy,
        block: suspend () -> TrashActionResult,
    ) {
        var claimed = false
        _uiState.update { state ->
            claimed = state.busy == TrashBusy.None
            if (claimed) state.copy(busy = busy) else state
        }
        if (!claimed) return
        loadJob?.cancel()
        viewModelScope.launch {
            var result: TrashActionResult? = null
            var published: TrashMessage? = null
            try {
                result = block()
                published = result.message.copy(generation = ++nextGeneration)
            } finally {
                val itemsUpdate = result?.itemsUpdate
                val refreshed = if (itemsUpdate == null) {
                    try {
                        notes.trashed().map { it.toEntry() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
                _uiState.update { state ->
                    val nextItems = when {
                        itemsUpdate != null -> itemsUpdate(state.items)
                        refreshed != null -> refreshed
                        else -> state.items
                    }
                    val nextLoadFailed = when {
                        itemsUpdate != null || refreshed != null -> false
                        else -> state.loadFailed
                    }
                    state.copy(
                        items = nextItems,
                        isLoading = false,
                        loadFailed = nextLoadFailed,
                        busy = TrashBusy.None,
                        message = published ?: state.message,
                    )
                }
            }
        }
    }

    companion object {
        fun factory(notes: NoteStore): ViewModelProvider.Factory = viewModelFactory {
            initializer { TrashViewModel(notes) }
        }
    }
}

private data class TrashActionResult(
    val message: TrashMessage,
    val itemsUpdate: ((List<TrashEntry>) -> List<TrashEntry>)? = null,
)

private fun TrashedNote.toEntry(): TrashEntry = TrashEntry(
    trashId = trashId,
    title = title,
    originalPath = originalPath.relativePath,
    deletedAt = deletedAt,
)

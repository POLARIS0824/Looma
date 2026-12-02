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

class TrashViewModel internal constructor(
    private val notes: NoteStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(TrashUiState())
    internal val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null
    private var nextGeneration: Long = 0L

    internal fun load() {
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

    internal fun restore(trashId: String) {
        runAction(TrashBusy.Row(trashId)) {
            try {
                val restoredId = notes.restoreTrashed(listOf(trashId)).restored.singleOrNull()
                if (restoredId != null) {
                    TrashMessage(TrashNotice.Restored, undo = restoredId, generation = 0L)
                } else {
                    TrashMessage(TrashNotice.RestoreFailed, generation = 0L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashMessage(TrashNotice.RestoreFailed, generation = 0L)
            }
        }
    }

    internal fun undo(id: NoteId) {
        runAction(TrashBusy.Row(id.path.relativePath)) {
            try {
                notes.trash(id)
                TrashMessage(TrashNotice.Undone, generation = 0L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashMessage(TrashNotice.UndoFailed, generation = 0L)
            }
        }
    }

    internal fun askDelete(entry: TrashEntry) {
        _uiState.update { state ->
            if (state.busy == TrashBusy.None) {
                state.copy(confirm = TrashConfirm.DeleteOne(entry))
            } else {
                state
            }
        }
    }

    internal fun confirmDelete() {
        val entry = (_uiState.value.confirm as? TrashConfirm.DeleteOne)?.entry ?: return
        _uiState.update { it.copy(confirm = null) }
        runAction(TrashBusy.Row(entry.trashId)) {
            try {
                val outcome = notes.deleteTrashed(listOf(entry.trashId))
                val notice = if (outcome.succeeded > 0) TrashNotice.Deleted else TrashNotice.ActionFailed
                TrashMessage(notice, generation = 0L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashMessage(TrashNotice.ActionFailed, generation = 0L)
            }
        }
    }

    internal fun askEmpty() {
        _uiState.update { state ->
            if (state.canBulk) {
                state.copy(confirm = TrashConfirm.EmptyTrash)
            } else {
                state
            }
        }
    }

    internal fun confirmEmpty() {
        if (_uiState.value.confirm != TrashConfirm.EmptyTrash) return
        _uiState.update { it.copy(confirm = null) }
        val ids = _uiState.value.items.map { it.trashId }
        if (ids.isEmpty()) return
        runAction(TrashBusy.Bulk) {
            try {
                val outcome = notes.deleteTrashed(ids)
                TrashMessage(TrashNotice.Emptied(outcome), generation = 0L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashMessage(TrashNotice.ActionFailed, generation = 0L)
            }
        }
    }

    internal fun dismissConfirm() {
        _uiState.update { it.copy(confirm = null) }
    }

    internal fun restoreAll() {
        val ids = _uiState.value.items.map { it.trashId }
        if (ids.isEmpty()) return
        runAction(TrashBusy.Bulk) {
            try {
                val result = notes.restoreTrashed(ids)
                TrashMessage(TrashNotice.RestoredAll(result.outcome), generation = 0L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TrashMessage(TrashNotice.RestoreFailed, generation = 0L)
            }
        }
    }

    internal fun onMessageShown() {
        _uiState.update { it.copy(message = null) }
    }

    private fun runAction(
        busy: TrashBusy,
        block: suspend () -> TrashMessage,
    ) {
        var claimed = false
        _uiState.update { state ->
            claimed = state.busy == TrashBusy.None
            if (claimed) state.copy(busy = busy) else state
        }
        if (!claimed) return
        loadJob?.cancel()
        viewModelScope.launch {
            var published: TrashMessage? = null
            try {
                published = block().copy(generation = ++nextGeneration)
            } finally {
                val refreshed = try {
                    notes.trashed().map { it.toEntry() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                _uiState.update { state ->
                    state.copy(
                        items = refreshed ?: state.items,
                        isLoading = false,
                        loadFailed = if (refreshed != null) false else state.loadFailed,
                        busy = TrashBusy.None,
                        message = published ?: state.message,
                    )
                }
            }
        }
    }

    companion object {
        internal fun factory(notes: NoteStore): ViewModelProvider.Factory = viewModelFactory {
            initializer { TrashViewModel(notes) }
        }
    }
}

private fun TrashedNote.toEntry(): TrashEntry = TrashEntry(
    trashId = trashId,
    title = title,
    originalPath = originalPath.relativePath,
    deletedAt = deletedAt,
)

package com.example.looma.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.NoteListing
import com.example.looma.core.index.NoteSort
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.model.parentFolder
import com.example.looma.core.note.NoteStore
import com.example.looma.core.note.RelocationStalledException
import com.example.looma.core.note.StalledRelocation
import com.example.looma.core.note.VaultFileException
import com.example.looma.core.note.VaultFileFailure
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class HomeLocalState(
    val path: FolderPath = FolderPath.Root,
    val isGridMode: Boolean = true,
    val sort: NoteSort = NoteSort.LAST_MODIFIED,
    val hasLoaded: Boolean = false,
    val isRefreshing: Boolean = false,
    val busy: HomeBusy = HomeBusy.Idle,
    val loadError: HomeError? = null,
    val recentReveal: RecentReveal? = null,
    val selection: HomeSelection = HomeSelection.None,
    val dialog: HomeFileDialog? = null,
    val message: HomeMessage? = null,
)

class HomeViewModel(
    private val notes: NoteStore,
    private val index: NoteIndex,
) : ViewModel() {
    private val local = MutableStateFlow(HomeLocalState())
    private var refreshJob: Job? = null
    private var revealGeneration = 0L
    private var messageGeneration = 0L
    private var dialogGeneration = 0L

    private val tree: StateFlow<HomeTree> = index.listing
        .map { listing ->
            if (listing == null) HomeTree.Empty
            else withContext(Dispatchers.Default) { HomeTree.build(listing) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeTree.Empty)

    val uiState: StateFlow<HomeUiState> = combine(
        index.listing,
        tree,
        notes.stalledRelocation,
        local,
        ::toUiState,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    private fun currentState(): HomeUiState =
        toUiState(index.listing.value, tree.value, notes.stalledRelocation.value, local.value)

    val isReady: Flow<Boolean> = uiState.map { !it.isLoading }.distinctUntilChanged()

    fun refresh(): Job = refresh(force = false)

    fun refreshFromUser() {
        if (currentState().isBusy) return
        local.update { it.copy(isRefreshing = true) }
        refresh(force = true)
    }

    private fun refresh(force: Boolean): Job {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            local.update { it.copy(loadError = null) }
            try {
                if (!force && index.listing.value == null) {
                    index.loadCached()
                }
                index.refresh(force = force)
                local.update { it.copy(hasLoaded = true, isRefreshing = false, loadError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                local.update { it.copy(hasLoaded = true, isRefreshing = false, loadError = HomeError.LoadFailed) }
            }
        }
        return refreshJob!!
    }

    fun openFolder(path: FolderPath) {
        if (!tree.value.contains(path)) return
        local.update {
            it.copy(
                path = path,
                selection = HomeSelection.None,
                dialog = null,
            )
        }
    }

    fun navigateUp() {
        val current = currentState().files
        if (current.isAtRoot) return
        openFolder(current.path.parentFolder())
    }

    fun toggleLayout() = local.update { it.copy(isGridMode = !it.isGridMode) }

    fun setSort(sort: NoteSort) = local.update { it.copy(sort = sort) }

    suspend fun createNote(title: String): NoteId? {
        if (!tryAcquireBusy(HomeBusy.CreatingNote)) return null
        return try {
            val folder = currentState().files.path
            val note = notes.create(title = title, folder = folder)
            val request = RecentReveal(++revealGeneration, note.id)
            local.update { it.copy(recentReveal = request) }
            note.id
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            local.update { it.copy(message = homeMessage(HomeNotice.CreateFailed)) }
            null
        } finally {
            releaseBusy(HomeBusy.CreatingNote)
        }
    }

    fun onRecentRevealed(request: RecentReveal) = local.update {
        if (it.recentReveal == request) it.copy(recentReveal = null) else it
    }

    fun onNoteClick(id: NoteId): NoteId? {
        val current = currentState()
        if (current.isBusy) return null
        val next = current.selection.tapNote(id) ?: return id
        local.update { it.copy(selection = next, dialog = null) }
        return null
    }

    fun onNoteLongClick(id: NoteId) {
        val current = currentState()
        if (current.isBusy) return
        local.update { it.copy(selection = current.selection.longPressNote(id), dialog = null) }
    }

    fun onNoteCtrlClick(id: NoteId) {
        val current = currentState()
        if (current.isBusy) return
        local.update { it.copy(selection = current.selection.ctrlClickNote(id), dialog = null) }
    }

    fun onNoteShiftClick(id: NoteId) {
        val current = currentState()
        if (current.isBusy) return
        val orderedIds = current.files.notes.map { it.id }
        local.update { it.copy(selection = current.selection.shiftClickNote(id, orderedIds), dialog = null) }
    }

    fun onFolderClick(folder: VaultFolder) {
        val current = currentState()
        if (current.isBusy) return
        val next = current.selection.tapFolder(folder)
        if (next == null) {
            openFolder(folder.path)
        } else {
            local.update { it.copy(selection = next, dialog = null) }
        }
    }

    fun onFolderLongClick(folder: VaultFolder) {
        val current = currentState()
        if (current.isBusy) return
        local.update { it.copy(selection = current.selection.longPressFolder(folder), dialog = null) }
    }

    fun clearSelection() = local.update {
        it.copy(selection = HomeSelection.None, dialog = null)
    }

    fun selectAllVisibleNotes() {
        val current = currentState()
        if (current.isBusy) return
        val visibleIds = current.files.notes.mapTo(LinkedHashSet()) { it.id }
        if (visibleIds.isEmpty()) return
        local.update {
            it.copy(
                selection = HomeSelection.Notes.of(visibleIds),
                dialog = null,
            )
        }
    }

    fun startRename() {
        val current = currentState()
        if (current.isBusy) return
        val item = current.selectedNotes.singleOrNull() ?: return
        local.update {
            it.copy(dialog = HomeFileDialog.Rename(item.id, item.id.fileName, id = nextDialogId()))
        }
    }

    fun startProperties() {
        val current = currentState()
        if (current.isBusy) return
        val item = current.selectedNotes.singleOrNull() ?: return
        val request = HomeFileDialog.LoadingProperties(item.id)
        local.update { it.copy(dialog = request) }
        viewModelScope.launch {
            val properties = try {
                notes.properties(request.noteId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val failureGeneration = if (properties == null) ++messageGeneration else 0L
            val snapshot = currentState()
            val updated = snapshot.finishProperties(request, properties, failureGeneration)
            if (updated !== snapshot) {
                local.update {
                    if (it.dialog !== request) it
                    else it.copy(dialog = updated.dialog, message = updated.message)
                }
            }
        }
    }

    fun startNewFolder() {
        if (currentState().isBusy) return
        local.update {
            it.copy(dialog = HomeFileDialog.NewFolder(id = nextDialogId()))
        }
    }

    fun startFolderRename() {
        val current = currentState()
        if (current.isBusy) return
        val folder = current.selectedFolder ?: return
        local.update {
            it.copy(dialog = HomeFileDialog.RenameFolder(folder.path, folder.name, id = nextDialogId()))
        }
    }

    fun startFolderDelete() {
        val current = currentState()
        if (current.isBusy) return
        val folder = current.selectedFolder ?: return
        val vaultId = current.vault?.id ?: return
        runBusyAction {
            try {
                val paths = notes.folderNotePaths(folder.path, vaultId)
                local.update { state ->
                    val latestVaultId = index.listing.value?.vault?.id
                    val selectedFolder = state.selection.keepAlive(tree.value).selectedFolder
                    if (latestVaultId != vaultId || selectedFolder != folder) {
                        state
                    } else {
                        state.copy(
                            dialog = HomeFileDialog.DeleteFolder(folder.path, folder.name, paths, id = nextDialogId()),
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                local.update { it.copy(message = homeMessage(HomeNotice.ActionFailed)) }
            }
        }
    }

    fun startAbandonStalledRelocation() {
        val current = currentState()
        if (current.isBusy) return
        val stalled = current.stalledRelocation ?: return
        local.update {
            it.copy(dialog = HomeFileDialog.AbandonStalledRelocation(stalled, id = nextDialogId()))
        }
    }

    fun confirmAbandonStalledRelocation() {
        val dialog = currentState().dialog as? HomeFileDialog.AbandonStalledRelocation ?: return
        runDialogAction(dialog.id, refreshIndex = true) {
            notes.abandonStalledRelocation(dialog.stalled.journalId)
            homeMessage(HomeNotice.StalledRelocationAbandoned)
        }
    }

    fun abandonStalledRelocation() {
        val stalled = currentState().stalledRelocation ?: notes.stalledRelocation.value ?: return
        runBusyAction {
            try {
                notes.abandonStalledRelocation(stalled.journalId)
                finishAction(homeMessage(HomeNotice.StalledRelocationAbandoned), refreshIndex = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                local.update { it.copy(message = homeMessage(HomeNotice.ActionFailed)) }
            }
        }
    }

    fun dismissDialog() = local.update { it.copy(dialog = null) }

    fun confirmRename(dialog: HomeFileDialog.Rename, name: String) {
        val active = currentState().dialog as? HomeFileDialog.Rename ?: return
        if (active.id != dialog.id) return
        val trimmed = trimmedNameOrError(active, name) ?: return
        runDialogAction(active.id, refreshIndex = false) {
            val outcome = notes.renameNote(active.noteId, trimmed)
            homeMessage(
                notice = HomeNotice.Renamed(outcome.linksUpdated, outcome.linksFailed),
                undo = HomeUndo.RenameNote(outcome.note.id, active.initialName),
            )
        }
    }

    fun confirmNewFolder(name: String) {
        val dialog = currentState().dialog as? HomeFileDialog.NewFolder ?: return
        val trimmed = trimmedNameOrError(dialog, name) ?: return
        runDialogAction(dialog.id, refreshIndex = true) {
            val folder = notes.createFolder(currentState().files.path, trimmed)
            homeMessage(
                notice = HomeNotice.FolderCreated,
                undo = HomeUndo.DeleteFolder(folder.path, folder.vaultId),
            )
        }
    }

    fun confirmRenameFolder(name: String) {
        val dialog = currentState().dialog as? HomeFileDialog.RenameFolder ?: return
        val trimmed = trimmedNameOrError(dialog, name) ?: return
        val previousName = dialog.path.relativePath.substringAfterLast('/')
        runDialogAction(dialog.id, refreshIndex = true) {
            val renamed = notes.renameFolder(dialog.path, trimmed)
            homeMessage(
                notice = HomeNotice.FolderRenamed,
                undo = HomeUndo.RenameFolder(renamed.path, previousName),
            )
        }
    }

    fun confirmDeleteFolder() {
        val current = currentState()
        val dialog = current.dialog as? HomeFileDialog.DeleteFolder ?: return
        val vaultId = current.vault?.id ?: return
        runDialogAction(dialog.id, refreshIndex = true) {
            val result = notes.trashFolder(dialog.path, vaultId, dialog.paths)
            homeMessage(
                notice = if (result.directoryRemoved) {
                    HomeNotice.FolderDeleted(result.trashIds.size)
                } else {
                    HomeNotice.FolderKept(result.trashIds.size, result.failed)
                },
                undo = result.trashIds.takeIf { it.isNotEmpty() }?.let { HomeUndo.RestoreNotes(it, vaultId) },
            )
        }
    }

    fun moveSelectionTo(target: FolderPath?) {
        if (target == null) {
            local.update { it.copy(message = homeMessage(HomeNotice.InvalidMoveTarget)) }
            return
        }
        val state = currentState()
        if (state.isBusy) return
        when (val selection = state.selection) {
            HomeSelection.None -> Unit
            is HomeSelection.Folder -> moveFolderTo(selection.folder, target)
            is HomeSelection.Notes -> moveNotesTo(state.selectedNotes, target)
        }
    }

    private fun moveNotesTo(selected: List<NoteEntry>, target: FolderPath) {
        if (selected.isEmpty()) return
        runBusyAction {
            val result = try {
                val moved = notes.moveNotes(selected.map { it.id }, target)
                    .map { (id, destination) -> MovedNote(id.copy(path = destination), id.path) }
                NoteBatchResult(moved, selected.size - moved.size, null)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                NoteBatchResult(emptyList(), selected.size, error)
            }
            val count = result.completed.size
            val notice = when {
                count == 0 -> (result.failure as? VaultFileException)?.toNotice() ?: HomeNotice.ActionFailed
                result.failed > 0 -> HomeNotice.MovePartial(count, result.failed)
                else -> HomeNotice.Moved(count)
            }
            val moved = result.completed.filter { it.id.path != it.originalPath }
            val undo = moved.takeIf { it.isNotEmpty() }?.let { HomeUndo.MoveNotes(it) }
            finishNoteBatch(result, homeMessage(notice, undo))
        }
    }

    private fun moveFolderTo(folder: VaultFolder, target: FolderPath) {
        runBusyAction {
            try {
                val moved = notes.moveFolder(folder.path, target)
                finishAction(
                    message = homeMessage(
                        notice = HomeNotice.FolderMoved,
                        undo = HomeUndo.MoveFolder(moved.path, folder.path.parentFolder()),
                    ),
                    refreshIndex = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: RelocationStalledException) {
                reportStalledRelocation()
            } catch (e: VaultFileException) {
                refreshIndexBestEffort()
                local.update { it.copy(message = homeMessage(e.toNotice())) }
            } catch (_: Exception) {
                refreshIndexBestEffort()
                local.update { it.copy(message = homeMessage(HomeNotice.ActionFailed)) }
            }
        }
    }

    fun deleteSelected() {
        val state = currentState()
        val vaultId = state.vault?.id ?: return
        if (state.selectedNotes.isEmpty()) return
        runBusyAction {
            val result = processNotes(state.selectedNotes) { note -> notes.trash(note.id).trashId }
            val count = result.completed.size
            val notice = when {
                count == 0 -> HomeNotice.ActionFailed
                result.failed > 0 -> HomeNotice.DeletePartial(count, result.failed)
                else -> HomeNotice.Deleted(count)
            }
            val undo = result.completed.takeIf { it.isNotEmpty() }?.let { HomeUndo.RestoreNotes(it, vaultId) }
            finishNoteBatch(result, homeMessage(notice, undo))
        }
    }

    fun undo(action: HomeUndo) {
        val needsRefresh = action is HomeUndo.RenameFolder ||
            action is HomeUndo.MoveFolder ||
            action is HomeUndo.DeleteFolder ||
            action is HomeUndo.RestoreNotes
        runBusyAction {
            try {
                finishAction(homeMessage(applyUndo(action)), refreshIndex = needsRefresh)
            } catch (e: RelocationStalledException) {
                reportStalledRelocation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                finishAction(homeMessage(HomeNotice.UndoFailed), refreshIndex = needsRefresh)
            }
        }
    }

    fun onMessageShown() = local.update { it.copy(message = null) }

    private fun tryAcquireBusy(target: HomeBusy, clearDialogError: Boolean = false): Boolean {
        var acquired = false
        local.update { current ->
            if (current.busy != HomeBusy.Idle) {
                current
            } else {
                acquired = true
                current.copy(
                    busy = target,
                    dialog = if (clearDialogError) current.dialog?.withError(null) else current.dialog,
                )
            }
        }
        return acquired
    }

    private fun releaseBusy(target: HomeBusy) {
        local.update { current ->
            if (current.busy == target) current.copy(busy = HomeBusy.Idle) else current
        }
    }

    private fun runBusyAction(action: suspend () -> Unit) {
        if (!tryAcquireBusy(HomeBusy.RunningAction, clearDialogError = true)) return
        viewModelScope.launch {
            try {
                action()
            } finally {
                releaseBusy(HomeBusy.RunningAction)
            }
        }
    }

    private fun runDialogAction(
        dialogId: Long,
        refreshIndex: Boolean,
        message: suspend () -> HomeMessage,
    ) {
        if (!tryAcquireBusy(HomeBusy.RunningAction, clearDialogError = true)) return
        viewModelScope.launch {
            try {
                finishAction(message(), refreshIndex = refreshIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RelocationStalledException) {
                reportStalledRelocation()
            } catch (e: Exception) {
                val error = (e as? VaultFileException)?.failure?.toHomeFileError() ?: HomeFileError.GENERIC
                local.update { current ->
                    val active = current.dialog ?: return@update current
                    if (active.instanceId != dialogId) current else current.copy(dialog = active.withError(error))
                }
            } finally {
                releaseBusy(HomeBusy.RunningAction)
            }
        }
    }

    private suspend fun applyUndo(action: HomeUndo): HomeNotice = when (action) {
        is HomeUndo.RestoreNotes -> {
            val result = notes.restoreTrashed(action.trashIds, action.vaultId)
            undoNotice(result.outcome.succeeded, result.outcome.failed)
        }
        is HomeUndo.RenameNote -> {
            notes.renameNote(action.id, action.name)
            HomeNotice.Undone
        }
        is HomeUndo.MoveNotes -> {
            val succeeded = notes.restoreLocations(action.moves.associate { it.id to it.originalPath })
            undoNotice(succeeded, action.moves.size - succeeded)
        }
        is HomeUndo.RenameFolder -> {
            notes.renameFolder(action.path, action.name)
            HomeNotice.Undone
        }
        is HomeUndo.MoveFolder -> {
            notes.moveFolder(action.path, action.parent)
            HomeNotice.Undone
        }
        is HomeUndo.DeleteFolder -> {
            if (notes.deleteEmptyFolder(action.path, action.vaultId)) {
                HomeNotice.Undone
            } else {
                HomeNotice.UndoFailed
            }
        }
    }

    private fun undoNotice(succeeded: Int, failed: Int): HomeNotice = when {
        succeeded == 0 -> HomeNotice.UndoFailed
        failed > 0 -> HomeNotice.UndoPartial(succeeded, failed)
        else -> HomeNotice.Undone
    }

    private suspend fun <T> finishNoteBatch(result: NoteBatchResult<T>, message: HomeMessage) {
        val stalled = result.failure as? RelocationStalledException
        if (stalled != null && result.completed.isEmpty()) {
            reportStalledRelocation()
            return
        }
        finishAction(message, refreshIndex = false)
    }

    private suspend fun <I, T> processNotes(items: List<I>, operation: suspend (I) -> T): NoteBatchResult<T> {
        val completed = mutableListOf<T>()
        var failure: Exception? = null
        for (item in items) {
            try {
                completed += operation(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RelocationStalledException) {
                failure = e
                break
            } catch (e: IOException) {
                if (failure == null) failure = e
            } catch (e: Exception) {
                failure = e
                break
            }
        }
        return NoteBatchResult(completed, items.size - completed.size, failure)
    }

    private data class NoteBatchResult<T>(val completed: List<T>, val failed: Int, val failure: Exception?)

    private fun trimmedNameOrError(dialog: HomeFileDialog, name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            val id = dialog.instanceId
            if (id != null) {
                local.update { current ->
                    val active = current.dialog ?: return@update current
                    if (active.instanceId != id) {
                        current
                    } else {
                        current.copy(dialog = active.withError(HomeFileError.EMPTY_NAME))
                    }
                }
            }
            return null
        }
        return trimmed
    }

    private suspend fun reportStalledRelocation() {
        local.update { it.copy(dialog = null) }
        refreshIndexBestEffort()
        val notice = if (notes.stalledRelocation.value == null) {
            HomeNotice.StalledRelocationCompleted
        } else {
            HomeNotice.StalledRelocationUnfinished
        }
        local.update { it.copy(busy = HomeBusy.Idle, message = homeMessage(notice)) }
    }

    private suspend fun finishAction(message: HomeMessage, refreshIndex: Boolean) {
        if (refreshIndex) {
            refreshIndexBestEffort()
        }
        local.update {
            it.copy(
                busy = HomeBusy.Idle,
                dialog = null,
                selection = HomeSelection.None,
                message = message,
            )
        }
    }

    private suspend fun refreshIndexBestEffort() {
        try {
            index.refresh(force = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun homeMessage(notice: HomeNotice, undo: HomeUndo? = null): HomeMessage =
        HomeMessage(notice, undo, ++messageGeneration)

    private fun nextDialogId(): Long = ++dialogGeneration

    companion object {
        fun factory(notes: NoteStore, index: NoteIndex): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(notes, index) }
        }
    }
}

private fun toUiState(
    listing: NoteListing?,
    tree: HomeTree,
    stalled: StalledRelocation?,
    local: HomeLocalState,
): HomeUiState {
    val files = tree.files(local.path, local.sort)
    val selection = local.selection.keepAlive(tree)
    val selectedNotes = if (selection is HomeSelection.Notes) {
        tree.notes(local.sort).filter { it.id in selection.ids }
    } else {
        emptyList()
    }
    val recentItems = when {
        local.recentReveal == null -> emptyList()
        files.isAtRoot -> files.recents
        else -> tree.recents()
    }
    val recentReveal = local.recentReveal?.takeIf { request ->
        recentItems.any { it.id == request.noteId }
    }
    val error = local.loadError ?: listing?.unreadableCount?.takeIf { it > 0 }?.let(HomeError::UnreadableNotes)
    return HomeUiState(
        vault = listing?.vault,
        files = files,
        isGridMode = local.isGridMode,
        sort = local.sort,
        isLoading = listing == null && !local.hasLoaded,
        isRefreshing = local.isRefreshing,
        busy = local.busy,
        error = error,
        recentReveal = recentReveal,
        selection = selection,
        selectedNotes = selectedNotes,
        dialog = local.dialog,
        message = local.message,
        stalledRelocation = stalled,
    )
}

private fun VaultFileFailure.toHomeFileError(): HomeFileError = when (this) {
    VaultFileFailure.INVALID_NAME -> HomeFileError.INVALID_NAME
    VaultFileFailure.NAME_TAKEN, VaultFileFailure.ALREADY_EXISTS -> HomeFileError.NAME_TAKEN
    VaultFileFailure.RESTORE_CONFLICT -> HomeFileError.RESTORE_CONFLICT
    else -> HomeFileError.GENERIC
}

private fun VaultFileException.toNotice(): HomeNotice = when (failure) {
    VaultFileFailure.INVALID_PATH -> HomeNotice.InvalidMoveTarget
    VaultFileFailure.NAME_TAKEN, VaultFileFailure.ALREADY_EXISTS -> HomeNotice.NameTaken
    else -> HomeNotice.ActionFailed
}

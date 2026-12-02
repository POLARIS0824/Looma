package com.example.looma.feature.home

import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteSort
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.note.NoteProperties
import com.example.looma.core.note.StalledRelocation

internal enum class HomeTopBarMode { Root, Folder, Selection }

internal enum class HomeBusy { Idle, CreatingNote, RunningAction }

internal sealed interface HomeError {
    data class UnreadableNotes(val count: Int) : HomeError
    data object LoadFailed : HomeError
    data object CreateFailed : HomeError
}

internal enum class HomeFileError {
    EMPTY_NAME,
    INVALID_NAME,
    NAME_TAKEN,
    RESTORE_CONFLICT,
    GENERIC,
}

internal sealed interface HomeFileDialog {
    data class Rename(
        val noteId: NoteId,
        val initialName: String,
        val error: HomeFileError? = null,
        val id: Long = 0L,
    ) : HomeFileDialog

    class LoadingProperties(val noteId: NoteId) : HomeFileDialog

    data class Properties(val properties: NoteProperties) : HomeFileDialog

    data class NewFolder(
        val error: HomeFileError? = null,
        val id: Long = 0L,
    ) : HomeFileDialog

    data class RenameFolder(
        val path: FolderPath,
        val initialName: String,
        val error: HomeFileError? = null,
        val id: Long = 0L,
    ) : HomeFileDialog

    data class DeleteFolder(
        val path: FolderPath,
        val folderName: String,
        val paths: List<NotePath>,
        val error: HomeFileError? = null,
        val id: Long = 0L,
    ) : HomeFileDialog

    data class AbandonStalledRelocation(
        val stalled: StalledRelocation,
        val error: HomeFileError? = null,
        val id: Long = 0L,
    ) : HomeFileDialog
}

internal val HomeFileDialog.instanceId: Long?
    get() = when (this) {
        is HomeFileDialog.Rename -> id
        is HomeFileDialog.NewFolder -> id
        is HomeFileDialog.RenameFolder -> id
        is HomeFileDialog.DeleteFolder -> id
        is HomeFileDialog.AbandonStalledRelocation -> id
        is HomeFileDialog.LoadingProperties,
        is HomeFileDialog.Properties,
        -> null
    }

internal fun HomeFileDialog.withError(error: HomeFileError?): HomeFileDialog = when (this) {
    is HomeFileDialog.Rename -> copy(error = error)
    is HomeFileDialog.NewFolder -> copy(error = error)
    is HomeFileDialog.RenameFolder -> copy(error = error)
    is HomeFileDialog.DeleteFolder -> copy(error = error)
    is HomeFileDialog.AbandonStalledRelocation -> copy(error = error)
    is HomeFileDialog.LoadingProperties,
    is HomeFileDialog.Properties,
    -> this
}

internal data class RecentReveal(val generation: Long, val noteId: NoteId)

internal val NoteId.fileName: String
    get() = path.relativePath
        .substringAfterLast('/')
        .removeMarkdownSuffix()

internal data class HomeUiState(
    val vault: Vault? = null,
    val files: HomeFilesState = HomeFilesState(),
    val isGridMode: Boolean = true,
    val sort: NoteSort = NoteSort.LAST_MODIFIED,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val busy: HomeBusy = HomeBusy.Idle,
    val error: HomeError? = null,
    val recentReveal: RecentReveal? = null,
    val selection: HomeSelection = HomeSelection.None,
    val selectedNotes: List<NoteEntry> = emptyList(),
    val dialog: HomeFileDialog? = null,
    val message: HomeMessage? = null,
    val stalledRelocation: StalledRelocation? = null,
) {
    val vaultName: String get() = vault?.name?.takeIf { it.isNotBlank() } ?: "Looma"

    val topBarMode: HomeTopBarMode
        get() = when {
            selection != HomeSelection.None -> HomeTopBarMode.Selection
            files.isAtRoot -> HomeTopBarMode.Root
            else -> HomeTopBarMode.Folder
        }

    val isBrowsing: Boolean get() = !files.isAtRoot
    val isSelecting: Boolean get() = selection != HomeSelection.None
    val isBusy: Boolean get() = busy != HomeBusy.Idle
    val isCreating: Boolean get() = busy == HomeBusy.CreatingNote
    val isActionRunning: Boolean get() = busy == HomeBusy.RunningAction
    val selectedFolder: VaultFolder? get() = selection.selectedFolder
    val selectedIds: Set<NoteId> get() = selection.noteIds
    val unreadableCount: Int get() = (error as? HomeError.UnreadableNotes)?.count ?: 0

    fun finishProperties(
        request: HomeFileDialog.LoadingProperties,
        properties: NoteProperties?,
        messageGeneration: Long = 0L,
    ): HomeUiState {
        if (dialog !== request) return this
        if (vault?.id != request.noteId.vaultId || selectedNotes.singleOrNull()?.id != request.noteId) {
            return copy(dialog = null)
        }
        return if (properties != null) {
            copy(dialog = HomeFileDialog.Properties(properties))
        } else {
            copy(dialog = null, message = HomeMessage(HomeNotice.ActionFailed, generation = messageGeneration))
        }
    }

    fun applyDialogError(dialogId: Long, error: HomeFileError): HomeUiState {
        val current = dialog ?: return this
        if (current.instanceId != dialogId) return this
        return copy(dialog = current.withError(error))
    }
}

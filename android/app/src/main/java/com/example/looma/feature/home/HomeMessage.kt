package com.example.looma.feature.home

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId

internal sealed interface HomeUndo {
    data class RestoreNotes(val trashIds: List<String>, val vaultId: VaultId) : HomeUndo
    data class RenameNote(val id: NoteId, val name: String) : HomeUndo
    data class MoveNotes(val moves: List<MovedNote>) : HomeUndo
    data class RenameFolder(val path: FolderPath, val name: String) : HomeUndo
    data class MoveFolder(val path: FolderPath, val parent: FolderPath) : HomeUndo
    data class DeleteFolder(val path: FolderPath, val vaultId: VaultId) : HomeUndo
}

internal data class MovedNote(val id: NoteId, val originalPath: NotePath)

internal data class HomeMessage(
    val notice: HomeNotice,
    val undo: HomeUndo? = null,
    val generation: Long = 0L,
)

internal sealed interface HomeNotice {
    data class Deleted(val count: Int) : HomeNotice
    data class Moved(val count: Int) : HomeNotice
    data class MovePartial(val succeeded: Int, val failed: Int) : HomeNotice
    data class DeletePartial(val succeeded: Int, val failed: Int) : HomeNotice
    data class UndoPartial(val succeeded: Int, val failed: Int) : HomeNotice
    data class Renamed(val linksUpdated: Int, val linksFailed: Int = 0) : HomeNotice
    data object FolderCreated : HomeNotice
    data object FolderRenamed : HomeNotice
    data object FolderMoved : HomeNotice
    data class FolderDeleted(val notes: Int) : HomeNotice
    data class FolderKept(val trashed: Int, val failed: Int) : HomeNotice
    data object CreateFailed : HomeNotice
    data object NameTaken : HomeNotice
    data object ActionFailed : HomeNotice
    data object InvalidMoveTarget : HomeNotice
    data object Undone : HomeNotice
    data object UndoFailed : HomeNotice
    data object StalledRelocationUnfinished : HomeNotice
    data object StalledRelocationCompleted : HomeNotice
    data object StalledRelocationAbandoned : HomeNotice
}

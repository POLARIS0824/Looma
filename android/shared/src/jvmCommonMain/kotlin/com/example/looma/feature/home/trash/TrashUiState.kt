package com.example.looma.feature.home.trash

import com.example.looma.core.model.NoteId
import com.example.looma.core.note.TrashBulkOutcome
import java.time.Instant

data class TrashEntry(
    val trashId: String,
    val title: String,
    val originalPath: String,
    val deletedAt: Instant,
)

sealed interface TrashBusy {
    data object None : TrashBusy
    data class Row(val trashId: String) : TrashBusy
    data object Bulk : TrashBusy
}

sealed interface TrashConfirm {
    data class DeleteOne(val entry: TrashEntry) : TrashConfirm
    data object EmptyTrash : TrashConfirm
}

sealed interface TrashNotice {
    data object Restored : TrashNotice
    data object RestoreFailed : TrashNotice
    data object Deleted : TrashNotice
    data object ActionFailed : TrashNotice
    data class RestoredAll(val outcome: TrashBulkOutcome) : TrashNotice
    data class Emptied(val outcome: TrashBulkOutcome) : TrashNotice
    data object Undone : TrashNotice
    data object UndoFailed : TrashNotice
}

data class TrashMessage(
    val notice: TrashNotice,
    val undo: NoteId? = null,
    val generation: Long,
)

data class TrashUiState(
    val items: List<TrashEntry> = emptyList(),
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val busy: TrashBusy = TrashBusy.None,
    val confirm: TrashConfirm? = null,
    val message: TrashMessage? = null,
) {
    val isEmpty: Boolean get() = !isLoading && !loadFailed && items.isEmpty()
    val canBulk: Boolean get() = items.isNotEmpty() && busy == TrashBusy.None
}

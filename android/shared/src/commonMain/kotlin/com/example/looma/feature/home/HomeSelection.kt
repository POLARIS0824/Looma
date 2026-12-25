package com.example.looma.feature.home

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.VaultFolder

sealed interface HomeSelection {
    data object None : HomeSelection

    data class Notes(
        val ids: Set<NoteId>,
        val anchor: NoteId? = null,
    ) : HomeSelection {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Notes && ids == other.ids)

        override fun hashCode(): Int = ids.hashCode()

        companion object {
            fun of(ids: Set<NoteId>, anchor: NoteId? = null): HomeSelection =
                if (ids.isEmpty()) None else Notes(ids, anchor?.takeIf { it in ids } ?: ids.lastOrNull())
        }
    }

    data class Folder(val folder: VaultFolder) : HomeSelection

    val noteIds: Set<NoteId> get() = (this as? Notes)?.ids.orEmpty()
    val selectedFolder: VaultFolder? get() = (this as? Folder)?.folder
}

fun HomeSelection.tapNote(id: NoteId): HomeSelection? = when (this) {
    HomeSelection.None -> null
    is HomeSelection.Folder -> HomeSelection.Notes.of(setOf(id), anchor = id)
    is HomeSelection.Notes -> {
        val next = if (id in ids) ids - id else ids + id
        HomeSelection.Notes.of(next, anchor = if (id in next) id else anchor)
    }
}

fun HomeSelection.ctrlClickNote(id: NoteId): HomeSelection = when (this) {
    HomeSelection.None, is HomeSelection.Folder -> HomeSelection.Notes.of(setOf(id), anchor = id)
    is HomeSelection.Notes -> {
        val next = if (id in ids) ids - id else ids + id
        HomeSelection.Notes.of(next, anchor = if (id in next) id else anchor)
    }
}

fun HomeSelection.shiftClickNote(id: NoteId, orderedIds: List<NoteId>): HomeSelection {
    val targetIndex = orderedIds.indexOf(id)
    if (targetIndex < 0) return ctrlClickNote(id)
    val anchorId = (this as? HomeSelection.Notes)?.anchor ?: (this as? HomeSelection.Notes)?.ids?.lastOrNull()
    val anchorIndex = anchorId?.let { orderedIds.indexOf(it) }?.takeIf { it >= 0 } ?: targetIndex
    val start = minOf(anchorIndex, targetIndex)
    val end = maxOf(anchorIndex, targetIndex)
    val rangeIds = orderedIds.subList(start, end + 1).toSet()
    val existing = (this as? HomeSelection.Notes)?.ids.orEmpty()
    return HomeSelection.Notes.of(existing + rangeIds, anchor = orderedIds[anchorIndex])
}

fun HomeSelection.longPressNote(id: NoteId): HomeSelection = when (this) {
    is HomeSelection.Notes -> HomeSelection.Notes.of(ids + id, anchor = id)
    else -> HomeSelection.Notes.of(setOf(id), anchor = id)
}

fun HomeSelection.tapFolder(folder: VaultFolder): HomeSelection? = when (this) {
    HomeSelection.None -> null
    is HomeSelection.Folder -> if (this.folder.path == folder.path) {
        HomeSelection.None
    } else {
        HomeSelection.Folder(folder)
    }
    is HomeSelection.Notes -> HomeSelection.Folder(folder)
}

fun HomeSelection.longPressFolder(folder: VaultFolder): HomeSelection =
    HomeSelection.Folder(folder)

package com.example.looma.feature.home

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.VaultFolder

internal sealed interface HomeSelection {
    data object None : HomeSelection

    data class Notes(val ids: Set<NoteId>) : HomeSelection {
        companion object {
            fun of(ids: Set<NoteId>): HomeSelection = if (ids.isEmpty()) None else Notes(ids)
        }
    }

    data class Folder(val folder: VaultFolder) : HomeSelection

    val noteIds: Set<NoteId> get() = (this as? Notes)?.ids.orEmpty()
    val selectedFolder: VaultFolder? get() = (this as? Folder)?.folder
}

internal fun HomeSelection.tapNote(id: NoteId): HomeSelection? = when (this) {
    HomeSelection.None -> null
    is HomeSelection.Folder -> HomeSelection.Notes.of(setOf(id))
    is HomeSelection.Notes -> HomeSelection.Notes.of(if (id in ids) ids - id else ids + id)
}

internal fun HomeSelection.longPressNote(id: NoteId): HomeSelection = when (this) {
    is HomeSelection.Notes -> HomeSelection.Notes.of(ids + id)
    else -> HomeSelection.Notes.of(setOf(id))
}

internal fun HomeSelection.tapFolder(folder: VaultFolder): HomeSelection? = when (this) {
    HomeSelection.None -> null
    is HomeSelection.Folder -> if (this.folder.path == folder.path) {
        HomeSelection.None
    } else {
        HomeSelection.Folder(folder)
    }
    is HomeSelection.Notes -> HomeSelection.Folder(folder)
}

internal fun HomeSelection.longPressFolder(folder: VaultFolder): HomeSelection =
    HomeSelection.Folder(folder)

internal fun HomeSelection.keepAlive(tree: HomeTree): HomeSelection = when (this) {
    HomeSelection.None -> this
    is HomeSelection.Notes -> HomeSelection.Notes.of(ids.filterTo(mutableSetOf()) { it in tree.ids })
    is HomeSelection.Folder -> if (tree.contains(folder.path)) this else HomeSelection.None
}

package com.example.looma.feature.home

import androidx.compose.runtime.Immutable
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteListing
import com.example.looma.core.index.NoteSort
import com.example.looma.core.index.sortedByNote
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.model.parentFolder
import java.util.Locale

internal const val RECENT_LIMIT = 10

@Immutable
internal data class HomeCrumb(val path: FolderPath, val label: String?)

@Immutable
internal data class HomeFilesState(
    val path: FolderPath = FolderPath.Root,
    val crumbs: List<HomeCrumb> = emptyList(),
    val recents: List<NoteEntry> = emptyList(),
    val folders: List<VaultFolder> = emptyList(),
    val notes: List<NoteEntry> = emptyList(),
) {
    val isAtRoot: Boolean get() = path == FolderPath.Root
    val isEmpty: Boolean get() = folders.isEmpty() && notes.isEmpty()
}

internal class HomeTree private constructor(
    private val foldersByParent: Map<FolderPath, List<VaultFolder>>,
    private val ordered: Map<NoteSort, List<NoteEntry>>,
    private val notesByParent: Map<NoteSort, Map<FolderPath, List<NoteEntry>>>,
    private val folderNames: Map<FolderPath, String>,
    allNotes: List<NoteEntry>,
) {
    val ids: Set<NoteId> = allNotes.mapTo(mutableSetOf()) { it.id }

    fun notes(sort: NoteSort): List<NoteEntry> = ordered[sort].orEmpty()

    fun contains(path: FolderPath): Boolean =
        path == FolderPath.Root || folderNames.containsKey(path)

    fun files(path: FolderPath, sort: NoteSort): HomeFilesState {
        val target = if (contains(path)) path else FolderPath.Root
        return HomeFilesState(
            path = target,
            crumbs = crumbs(target),
            recents = if (target == FolderPath.Root) recents() else emptyList(),
            folders = foldersByParent[target].orEmpty(),
            notes = notesByParent[sort]?.get(target).orEmpty(),
        )
    }

    fun recents(limit: Int = RECENT_LIMIT): List<NoteEntry> =
        notes(NoteSort.LAST_MODIFIED).take(limit)

    private fun crumbs(path: FolderPath): List<HomeCrumb> {
        if (path == FolderPath.Root) return emptyList()
        val crumbs = mutableListOf(HomeCrumb(FolderPath.Root, null))
        var current = ""
        path.relativePath.split('/').forEach { segment ->
            current = if (current.isEmpty()) segment else "$current/$segment"
            val folderPath = FolderPath(current)
            crumbs += HomeCrumb(folderPath, folderNames[folderPath] ?: segment)
        }
        return crumbs
    }

    companion object {
        val Empty: HomeTree = HomeTree(emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyList())

        fun build(listing: NoteListing): HomeTree {
            val known = LinkedHashMap<FolderPath, VaultFolder>()
            listing.folders.forEach { folder ->
                if (folder.path == FolderPath.Root) return@forEach
                known.putIfAbsent(folder.path, folder)
                var parent = folder.path.parentFolder()
                while (parent != FolderPath.Root && parent !in known) {
                    known[parent] = VaultFolder(folder.vaultId, parent)
                    parent = parent.parentFolder()
                }
            }
            listing.items.forEach { note ->
                var parent = note.id.path.parentFolder()
                while (parent != FolderPath.Root && parent !in known) {
                    known[parent] = VaultFolder(note.id.vaultId, parent)
                    parent = parent.parentFolder()
                }
            }
            val ordered = NoteSort.entries.associateWith { listing.items.sortedByNote(it) }
            val foldersByParent = known.values
                .sortedWith(
                    compareBy<VaultFolder> { it.name.lowercase(Locale.ROOT) }
                        .thenBy { it.path.relativePath },
                )
                .groupBy { it.path.parentFolder() }
            return HomeTree(
                foldersByParent = foldersByParent,
                ordered = ordered,
                notesByParent = ordered.mapValues { (_, sorted) -> sorted.groupBy { it.id.path.parentFolder() } },
                folderNames = known.mapValues { it.value.name },
                allNotes = listing.items,
            )
        }
    }
}

package com.example.looma.core.index

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.vault.VaultRepository
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class NoteEntry(
    val id: NoteId,
    val title: String,
    val modifiedAt: Instant,
    val tags: Set<String>,
    val coverPath: String?,
    val markdownSnippet: String,
)

data class NoteListing(
    val vault: Vault,
    val items: List<NoteEntry>,
    val folders: List<VaultFolder>,
    val unreadableCount: Int,
    val complete: Boolean,
    val version: Long?,
)

class NoteIndex internal constructor(
    private val store: IndexStore,
    files: NoteFiles,
    private val vaults: VaultRepository,
) {
    private val scanner = VaultScanner(store, files)
    private val _listing = MutableStateFlow<NoteListing?>(null)
    val listing: StateFlow<NoteListing?> = _listing.asStateFlow()

    suspend fun loadCached(): NoteListing? = withContext(Dispatchers.IO) {
        val vault = vaults.requireCurrentVault()
        val current = _listing.value
        if (current != null && current.vault == vault) return@withContext current

        val cached = store.load(vault.id)
        if (cached.isEmpty()) return@withContext null

        NoteListing(
            vault = vault,
            items = cached.map { it.toEntry() }.sortedByDescending { it.modifiedAt },
            folders = emptyList(),
            unreadableCount = 0,
            complete = false,
            version = store.version(vault.id),
        ).also { _listing.value = it }
    }

    suspend fun refresh(force: Boolean = false): NoteListing {
        val vault = vaults.requireCurrentVault()
        val scan = scanner.scan(vault, force = force)
        return NoteListing(
            vault = vault,
            items = scan.notes.map { it.toEntry() }.sortedByDescending { it.modifiedAt },
            folders = scan.folders,
            unreadableCount = scan.unreadableCount,
            complete = scan.complete,
            version = scan.version,
        ).also { _listing.value = it }
    }

    private fun IndexedNote.toEntry() = NoteEntry(
        id = id,
        title = title,
        modifiedAt = modifiedAt,
        tags = tags.toSet(),
        coverPath = coverPath,
        markdownSnippet = snippet,
    )
}
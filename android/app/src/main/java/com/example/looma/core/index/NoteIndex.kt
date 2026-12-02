package com.example.looma.core.index

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// core/index 的对外门面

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

sealed interface IndexChange {
    data class Updated(
        val vault: Vault,
        val upserts: List<NoteEntry>,
        val removed: List<NotePath>,
        val version: Long,
    ) : IndexChange
}

class NoteIndex internal constructor(
    private val store: IndexStore,
    files: NoteFiles,
    private val vaults: VaultRepository,
    private val notes: NoteStore,
    scope: CoroutineScope,
) {
    private val scanner = VaultScanner(store, files)
    private val _listing = MutableStateFlow<NoteListing?>(null)
    val listing: StateFlow<NoteListing?> = _listing.asStateFlow()
    val changes: SharedFlow<IndexChange> = store.changes

    init {
        scope.launch {
            store.changes.collect { change ->
                if (change is IndexChange.Updated) applyUpdate(change)
            }
        }
    }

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
        notes.recoverPending(vault, retryStalled = true)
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

    suspend fun wikiContext(id: NoteId): WikiContext = store.wikiContext(id)

    private fun applyUpdate(change: IndexChange.Updated) {
        _listing.update { current ->
            if (current == null || current.vault.id != change.vault.id) return@update current
            val currentVersion = current.version
            if (currentVersion != null && change.version <= currentVersion) return@update current
            val byPath = current.items.associateByTo(LinkedHashMap()) { it.id.path }
            for (path in change.removed) byPath.remove(path)
            for (entry in change.upserts) byPath[entry.id.path] = entry
            current.copy(
                items = byPath.values.sortedByDescending { it.modifiedAt },
                version = change.version,
            )
        }
    }
}

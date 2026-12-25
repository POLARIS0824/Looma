package com.example.looma.core.index

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.LinkHint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.StableRead
import com.example.looma.core.note.fingerprint
import java.io.File
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryIndexStore(
    private val files: NoteFiles,
) : IndexStorePort {
    private val writeMutex = Mutex()
    private val notesByVault = mutableMapOf<VaultId, MutableMap<NotePath, IndexedNote>>()
    private val versions = mutableMapOf<VaultId, Long>()
    private val _changes = MutableSharedFlow<IndexChange>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val changes: SharedFlow<IndexChange> = _changes.asSharedFlow()

    override suspend fun apply(change: NoteChange) {
        if (change.changed.isEmpty() && change.removed.isEmpty()) return
        val upserts = mutableListOf<IndexedNote>()
        val removed = change.removed.toMutableList()
        for (item in change.changed) {
            val written = item.written
            if (written != null) {
                upserts += buildIndexedNote(change.vault, item.path, written.text, written.fingerprint)
            } else {
                val file = File(File(change.vault.rootPath).canonicalFile, item.path.relativePath)
                when (val read = files.readStable(change.vault, item.path, file.fingerprint())) {
                    is StableRead.Read -> upserts += buildIndexedNote(
                        change.vault,
                        item.path,
                        read.text,
                        read.fingerprint,
                    )
                    StableRead.Missing -> removed += item.path
                    StableRead.Changed, StableRead.Unreadable -> Unit
                }
            }
        }
        if (upserts.isEmpty() && removed.isEmpty()) return
        val delta = IndexDelta(change.vault.id, upserts = upserts, removed = removed)
        val newVersion = commit(delta, expectedVersion = null) ?: return
        _changes.tryEmit(
            IndexChange.Updated(
                vault = change.vault,
                upserts = upserts.map { it.toEntry() },
                removed = removed,
                version = newVersion,
            ),
        )
    }

    override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = writeMutex.withLock {
        notesByVault[vaultId].orEmpty().mapValues { (_, note) ->
            LinkHint(
                fingerprint = note.fingerprint,
                links = note.links,
                hasCover = note.coverPath != null,
            )
        }
    }

    override suspend fun loadListing(vaultId: VaultId): List<IndexedListingNote> = writeMutex.withLock {
        notesByVault[vaultId].orEmpty().values.map { note ->
            IndexedListingNote(
                entry = note.toEntry(),
                fingerprint = note.fingerprint,
            )
        }
    }

    override suspend fun version(vaultId: VaultId): Long = writeMutex.withLock {
        versions[vaultId] ?: 0L
    }

    override suspend fun applyIfVersion(vault: Vault, delta: IndexDelta, expectedVersion: Long): Boolean {
        val newVersion = commit(delta, expectedVersion) ?: return false
        if (delta.upserts.isNotEmpty() || delta.removed.isNotEmpty()) {
            _changes.tryEmit(
                IndexChange.Updated(
                    vault = vault,
                    upserts = delta.upserts.map { it.toEntry() },
                    removed = delta.removed,
                    version = newVersion,
                ),
            )
        }
        return true
    }

    override suspend fun wikiContext(id: NoteId): WikiContext = writeMutex.withLock {
        val entries = notesByVault[id.vaultId].orEmpty().values.associate { note ->
            note.id to WikiSnapshot.Entry(
                title = note.title,
                targets = note.links,
            )
        }
        WikiSnapshot.fromProjection(id.vaultId, entries).context(id)
    }

    private suspend fun commit(delta: IndexDelta, expectedVersion: Long?): Long? = writeMutex.withLock {
        val current = versions[delta.vaultId] ?: 0L
        if (expectedVersion != null && current != expectedVersion) return@withLock null
        if (delta.upserts.isNotEmpty() || delta.removed.isNotEmpty()) {
            val map = notesByVault.getOrPut(delta.vaultId) { LinkedHashMap() }
            for (note in delta.upserts) map[note.id.path] = note
            for (path in delta.removed) map.remove(path)
            val next = current + 1
            versions[delta.vaultId] = next
            return@withLock next
        }
        current
    }
}

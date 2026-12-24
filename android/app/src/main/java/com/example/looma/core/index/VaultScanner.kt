package com.example.looma.core.index

import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.StableRead
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class IndexScan(
    val notes: List<NoteEntry>,
    val folders: List<VaultFolder>,
    val unreadableCount: Int,
    val complete: Boolean,
    val version: Long?,
)

internal class VaultScanner(
    private val store: IndexStore,
    private val files: NoteFiles,
) {
    suspend fun scan(vault: Vault, force: Boolean = false): IndexScan = withContext(Dispatchers.IO) {
        scanAttempt(vault, retryOnConflict = true, force = force)
    }

    private suspend fun scanAttempt(vault: Vault, retryOnConflict: Boolean, force: Boolean): IndexScan {
        val version = store.version(vault.id)
        val tree = files.scan(vault)
        val indexed = store.loadListing(vault.id)
        val reindex = if (force) tree.notes.keys else emptySet()
        val plan = planScan(indexed, tree.notes, reindex)
            .let { if (tree.complete) it else it.copy(removed = emptyList()) }
        val indexedByPath = indexed.associateBy { it.entry.id.path }

        val fresh = mutableListOf<IndexedNote>()
        val retained = mutableListOf<NoteEntry>()
        var unreadable = 0
        var sawConcurrentChange = false

        for (path in plan.toRead) {
            coroutineContext.ensureActive()
            when (val read = files.readStable(vault, path, tree.notes.getValue(path))) {
                is StableRead.Read -> fresh += buildIndexedNote(vault, path, read.text, read.fingerprint)
                StableRead.Missing -> {
                    sawConcurrentChange = true
                    indexedByPath[path]?.entry?.let(retained::add)
                }
                StableRead.Changed -> {
                    sawConcurrentChange = true
                    if (!retryOnConflict) unreadable++
                    indexedByPath[path]?.entry?.let(retained::add)
                }
                StableRead.Unreadable -> {
                    unreadable++
                    indexedByPath[path]?.entry?.let(retained::add)
                }
            }
        }

        if (sawConcurrentChange && retryOnConflict) {
            return scanAttempt(vault, retryOnConflict = false, force = force)
        }

        val delta = IndexDelta(vault.id, upserts = fresh, removed = plan.removed)
        val applied = store.applyIfVersion(vault, delta, expectedVersion = version)
        if (!applied && retryOnConflict) {
            return scanAttempt(vault, retryOnConflict = false, force = force)
        }

        val notes = if (applied) {
            plan.kept.map { it.entry } + fresh.map { it.toEntry() } + retained
        } else {
            store.loadListing(vault.id).map { it.entry }
        }
        val nextVersion = if (applied) version + (if (fresh.isEmpty() && plan.removed.isEmpty()) 0 else 1) else null
        return IndexScan(
            notes = notes,
            folders = tree.folders,
            unreadableCount = unreadable,
            complete = tree.complete && applied,
            version = nextVersion,
        )
    }
}

private data class ScanPlan(
    val toRead: List<NotePath>,
    val kept: List<IndexedListingNote>,
    val removed: List<NotePath>,
)

private fun planScan(
    indexed: List<IndexedListingNote>,
    onDisk: Map<NotePath, FileFingerprint>,
    reindex: Set<NotePath>,
): ScanPlan {
    val indexedByPath = indexed.associateBy { it.entry.id.path }
    return ScanPlan(
        toRead = onDisk.entries
            .filter { (path, fp) -> path in reindex || indexedByPath[path]?.fingerprint != fp }
            .map { it.key },
        kept = indexed.filter { it.entry.id.path !in reindex && onDisk[it.entry.id.path] == it.fingerprint },
        removed = indexed.filter { it.entry.id.path !in onDisk }.map { it.entry.id.path },
    )
}
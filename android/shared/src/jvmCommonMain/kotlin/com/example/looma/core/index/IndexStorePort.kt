package com.example.looma.core.index

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteIndexPort
import kotlinx.coroutines.flow.SharedFlow

data class IndexDelta(
    val vaultId: VaultId,
    val upserts: List<IndexedNote> = emptyList(),
    val removed: List<NotePath> = emptyList(),
)

data class IndexedListingNote(
    val entry: NoteEntry,
    val fingerprint: FileFingerprint,
)

interface IndexStorePort : NoteIndexPort {
    val changes: SharedFlow<IndexChange>
    suspend fun loadListing(vaultId: VaultId): List<IndexedListingNote>
    suspend fun version(vaultId: VaultId): Long
    suspend fun applyIfVersion(vault: Vault, delta: IndexDelta, expectedVersion: Long): Boolean
    suspend fun wikiContext(id: NoteId): WikiContext
}

fun IndexedNote.toEntry() = NoteEntry(
    id = id,
    title = title,
    modifiedAt = modifiedAt,
    tags = tags.toSet(),
    coverPath = coverPath,
    markdownSnippet = snippet,
)

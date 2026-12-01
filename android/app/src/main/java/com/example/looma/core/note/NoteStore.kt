package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultWriteCoordinator
import com.example.looma.domain.markdown.MarkdownIndex

class NoteStore(
    private val vaults: VaultRepository,
    private val index: NoteIndexPort,
) {
    suspend fun read(id: NoteId): Note {
        val vault = currentVault(id.vaultId)
        return NoteFileStore(vault).read(id, requireUtf8 = false).toNote()
    }

    suspend fun document(id: NoteId, requireUtf8: Boolean = true): NoteDocument {
        val vault = currentVault(id.vaultId)
        return NoteFileStore(vault).read(id, requireUtf8 = requireUtf8).toDocument()
    }

    suspend fun create(
        title: String,
        folder: FolderPath = FolderPath.Root,
        content: String = "",
        expected: VaultId? = null,
    ): Note = write(expected) { vault, store ->
        val created = store.create(title, folder, content)
        index.apply(NoteChange(vault, changed = listOf(created.toChangedNote())))
        created.toNote()
    }

    suspend fun save(id: NoteId, content: String, mode: NoteWriteMode): Note = write(id.vaultId) { vault, store ->
        val saved = store.save(id, content, mode)
        index.apply(NoteChange(vault, changed = listOf(saved.toChangedNote())))
        saved.toNote()
    }

    suspend fun saveConflictCopy(id: NoteId, content: String, previous: ConflictCopy?): ConflictCopy =
        write(id.vaultId) { vault, store ->
            val saved = store.saveConflictCopy(id, content, previous)
            index.apply(NoteChange(vault, changed = listOf(saved.toChangedNote())))
            ConflictCopy(saved.id, saved.revision)
        }

    suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy) = write(id.vaultId) { vault, store ->
        if (store.discardConflictCopy(id, copy)) {
            index.apply(NoteChange(vault, removed = listOf(copy.id.path)))
        }
    }

    suspend fun discardNote(id: NoteId, expectedRevision: NoteRevision) = write(id.vaultId) { vault, store ->
        store.discard(id, expectedRevision)
        index.apply(NoteChange(vault, removed = listOf(id.path)))
    }

    private suspend fun <T> write(expected: VaultId?, block: suspend (Vault, NoteFileStore) -> T): T {
        val vault = currentVault(expected)
        return VaultWriteCoordinator.write(vault) {
            block(vault, NoteFileStore(vault))
        }
    }

    private suspend fun currentVault(expected: VaultId?): Vault {
        val vault = vaults.requireCurrentVault()
        if (expected != null && vault.id != expected) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        return vault
    }

    private fun StoredMarkdown.toChangedNote(): ChangedNote =
        ChangedNote(id.path, fingerprint?.let { WrittenContent(content, it) })

    private fun StoredMarkdown.toDocument(): NoteDocument =
        NoteDocument(id = id, content = content, revision = revision, modifiedAt = modifiedAt)

    private fun StoredMarkdown.toNote(): Note {
        val fallback = id.path.relativePath.substringAfterLast('/').removeMarkdownSuffix()
        val ast = MarkdownIndex.extractMetadata(content)
        val title = extractNoteTitle(content, fallback, ast)
        return Note(
            id = id,
            title = title,
            content = content,
            modifiedAt = modifiedAt,
            tags = ast.tags,
            revision = revision,
        )
    }
}

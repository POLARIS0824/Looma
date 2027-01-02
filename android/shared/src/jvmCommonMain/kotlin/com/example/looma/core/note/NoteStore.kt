package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.ImageContext
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultWriteCoordinator
import com.example.looma.core.markdown.MarkdownIndex
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 整个 core/note 对外的唯一写入口，负责加锁（VaultWriteCoordinator.write）、跑崩溃恢复、执行迁移、同步索引
 */
class NoteStore(
    private val vaults: VaultProvider,
    private val index: NoteIndexPort,
) {
    private val stalledByVault = ConcurrentHashMap<VaultId, StalledRelocation>()
    private val _stalledRelocation = MutableStateFlow<StalledRelocation?>(null)
    val stalledRelocation: StateFlow<StalledRelocation?> = _stalledRelocation.asStateFlow()

    suspend fun read(id: NoteId): Note {
        val vault = currentVault(id.vaultId)
        return NoteFileStore(vault).read(id, requireUtf8 = false).toNote()
    }

    suspend fun document(id: NoteId, requireUtf8: Boolean = true): NoteDocument {
        val vault = currentVault(id.vaultId)
        return NoteFileStore(vault).read(id, requireUtf8 = requireUtf8).toDocument()
    }

    suspend fun properties(id: NoteId): NoteProperties {
        val vault = currentVault(id.vaultId)
        val stored = NoteFileStore(vault).read(id, requireUtf8 = false)
        val checkboxes = countCheckboxes(stored.content)
        return NoteProperties(
            path = id.path,
            sizeBytes = stored.sizeBytes,
            modifiedAt = stored.modifiedAt,
            words = countNoteWords(stored.content),
            characters = countNoteCharacters(stored.content),
            checkboxesDone = checkboxes.done,
            checkboxesTotal = checkboxes.total,
        )
    }

    suspend fun create(
        title: String,
        folder: FolderPath = FolderPath.Root,
        content: String = "",
        expected: VaultId? = null,
        lineEnding: LineEnding = LineEnding.LF,
    ): Note = write(expected) { vault, store ->
        val created = store.create(title, folder, content, lineEnding)
        index.apply(NoteChange(vault, changed = listOf(created.toChangedNote())))
        created.toNote()
    }

    suspend fun importMarkdown(
        title: String,
        content: String,
        sourceFile: File? = null,
        folder: FolderPath = FolderPath.Root,
        expected: VaultId? = null,
        lineEnding: LineEnding = LineEnding.LF,
    ): ImportMarkdownOutcome = write(expected) { vault, store ->
        val rules = VaultPathRules(File(vault.rootPath))
        val root = rules.rootDir
        val rootPath = root.toPath()
        if (sourceFile != null) {
            val canonicalSource = runCatching { sourceFile.canonicalFile }.getOrNull()
            if (
                canonicalSource != null &&
                canonicalSource.isFile &&
                canonicalSource.toPath().startsWith(rootPath)
            ) {
                val relative = canonicalSource.relativeTo(root).invariantSeparatorsPath
                val topSegment = relative.substringBefore('/')
                if (
                    relative.isNotEmpty() &&
                    relative.endsWith(VaultPathRules.MARKDOWN_SUFFIX, ignoreCase = true) &&
                    !topSegment.equals(".looma", ignoreCase = true) &&
                    !topSegment.equals(".trash", ignoreCase = true)
                ) {
                    return@write ImportMarkdownOutcome.AlreadyExists(NoteId(vault.id, NotePath(relative)))
                }
            }
        }
        val directory = rules.folderDirectory(folder)
        val base = safeFilename(title, "Untitled")
        val expectedName = "$base${VaultPathRules.MARKDOWN_SUFFIX}"
        val existingFile = directory.listFiles()
            ?.firstOrNull { candidate ->
                candidate.isFile &&
                    candidate.name.equals(expectedName, ignoreCase = true) &&
                    runCatching { candidate.canonicalFile.toPath().startsWith(rootPath) }.getOrDefault(false)
            }
        if (existingFile != null) {
            val relative = existingFile.canonicalFile.relativeTo(root).invariantSeparatorsPath
            return@write ImportMarkdownOutcome.AlreadyExists(NoteId(vault.id, NotePath(relative)))
        }
        val created = store.create(title, folder, content, lineEnding)
        index.apply(NoteChange(vault, changed = listOf(created.toChangedNote())))
        ImportMarkdownOutcome.Created(created.toNote())
    }

    suspend fun save(
        id: NoteId,
        content: String,
        mode: NoteWriteMode,
        lineEnding: LineEnding = LineEnding.LF,
    ): Note = write(id.vaultId) { vault, store ->
        val saved = store.save(id, content, mode, lineEnding)
        index.apply(NoteChange(vault, changed = listOf(saved.toChangedNote())))
        saved.toNote()
    }

    suspend fun saveConflictCopy(
        id: NoteId,
        content: String,
        previous: ConflictCopy?,
        lineEnding: LineEnding = LineEnding.LF,
    ): ConflictCopy =
        write(id.vaultId) { vault, store ->
            val saved = store.saveConflictCopy(id, content, previous, lineEnding)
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

    suspend fun trash(id: NoteId): TrashedNote = write(id.vaultId) { vault, store ->
        val trashed = store.trash(id)
        index.apply(NoteChange(vault, removed = listOf(id.path)))
        trashed
    }

    suspend fun trashNotes(ids: List<NoteId>, vaultId: VaultId? = null): TrashNotesOutcome {
        if (ids.isEmpty()) return TrashNotesOutcome(emptyList(), 0)
        val callerContext = currentCoroutineContext()
        callerContext.ensureActive()
        return write(vaultId) { vault, store ->
            val trashed = mutableListOf<TrashedNote>()
            try {
                val outcome = store.trashNotes(
                    ids = ids,
                    onTrashed = { trashed += it },
                    ensureActive = { callerContext.ensureActive() },
                )
                if (outcome.trashed.isNotEmpty()) {
                    index.apply(NoteChange(vault, removed = outcome.trashed.map { it.originalPath }))
                }
                outcome
            } catch (e: CancellationException) {
                if (trashed.isNotEmpty()) {
                    withContext(NonCancellable) {
                        index.apply(NoteChange(vault, removed = trashed.map { it.originalPath }))
                    }
                }
                throw e
            }
        }
    }

    suspend fun trashed(): List<TrashedNote> {
        val vault = currentVault(null)
        return NoteFileStore(vault).trashed()
    }

    suspend fun restoreTrashed(trashIds: List<String>, vaultId: VaultId? = null): TrashRestoreOutcome =
        write(vaultId) { vault, store ->
            val result = store.restoreTrashed(trashIds)
            if (result.restored.isNotEmpty()) {
                index.apply(NoteChange(vault, changed = result.restored.map { ChangedNote(it.path) }))
            }
            result
        }

    suspend fun deleteTrashed(trashIds: List<String>): TrashBulkOutcome = write(null) { _, store ->
        store.deleteTrashed(trashIds)
    }

    suspend fun createFolder(parent: FolderPath, name: String): VaultFolder = write(null) { vault, _ ->
        val rules = VaultPathRules(File(vault.rootPath))
        val directory = rules.createFolder(parent, name)
        VaultFolder(vault.id, FolderPath(directory.relativeTo(rules.rootDir).invariantSeparatorsPath))
    }

    suspend fun folderNotePaths(path: FolderPath, vaultId: VaultId): List<NotePath> {
        val vault = currentVault(vaultId)
        return withContext(Dispatchers.IO) { VaultPathRules(File(vault.rootPath)).folderNotePaths(path) }
    }

    suspend fun trashFolder(path: FolderPath, vaultId: VaultId, expected: List<NotePath>): FolderDeleteOutcome =
        write(vaultId) { vault, _ ->
            val result = VaultPathRules(File(vault.rootPath)).trashFolder(path, expected)
            if (result.records.isNotEmpty()) {
                index.apply(NoteChange(vault, removed = result.records.map { it.originalPath }))
            }
            FolderDeleteOutcome(result.records.map { it.trashId }, result.failed, result.directoryRemoved)
        }

    suspend fun deleteEmptyFolder(path: FolderPath, vaultId: VaultId): Boolean = write(vaultId) { vault, _ ->
        VaultPathRules(File(vault.rootPath)).deleteEmptyFolder(path)
    }

    suspend fun trashIf(
        vault: Vault,
        path: NotePath,
        notifyIndex: Boolean = true,
        condition: (File) -> Boolean,
    ): ExternalTrashResult =
        VaultWriteCoordinator.write(vault) {
            val result = NoteFileStore(vault).trashIf(path, condition)
            if (notifyIndex && result is ExternalTrashResult.Trashed) {
                index.apply(NoteChange(vault, removed = listOf(path)))
            }
            result
        }

    suspend fun imageContext(id: NoteId): ImageContext {
        val vault = currentVault(id.vaultId)
        return withContext(Dispatchers.IO) {
            val rules = VaultPathRules(File(vault.rootPath))
            ImageContext(
                vaultRoot = rules.rootDir.absolutePath,
                noteFile = rules.noteFile(id.path).absolutePath,
            )
        }
    }

    suspend fun writeAttachment(relativePath: String, bytes: ByteArray): File = write(null) { vault, _ ->
        val rules = VaultPathRules(File(vault.rootPath))
        val target = rules.attachmentFile(relativePath)
        target.parentFile?.let { parent ->
            if (!parent.isDirectory && !parent.mkdirs()) throw VaultFileException(VaultFileFailure.IO)
        }
        writeBytesAtomically(target, bytes)
        invalidateAttachmentIndex(rules.rootDir)
        target
    }

    suspend fun <T> writeAttachment(
        vaultId: VaultId,
        bytes: ByteArray,
        selectTarget: (root: File) -> Pair<File, Boolean>,
        formatResult: (root: File, file: File) -> T,
    ): T = write(vaultId) { vault, _ ->
        val rules = VaultPathRules(File(vault.rootPath))
        val root = rules.rootDir
        val (target, needsWrite) = selectTarget(root)
        val relativePath = target.canonicalFile.relativeTo(root).invariantSeparatorsPath
        val validatedTarget = rules.attachmentFile(relativePath)
        if (needsWrite) {
            validatedTarget.parentFile?.let { parent ->
                if (!parent.isDirectory && !parent.mkdirs()) throw VaultFileException(VaultFileFailure.IO)
            }
            writeBytesAtomically(validatedTarget, bytes)
        }
        invalidateAttachmentIndex(root)
        formatResult(root, validatedTarget)
    }

    suspend fun applyExternalChanges(
        vault: Vault,
        changed: List<NotePath>,
        removed: List<NotePath>,
        attachmentsChanged: Boolean = false,
    ) {
        if (changed.isEmpty() && removed.isEmpty() && !attachmentsChanged) return
        VaultWriteCoordinator.write(vault) {
            if (attachmentsChanged) invalidateAttachmentIndex(File(vault.rootPath))
            if (changed.isNotEmpty() || removed.isNotEmpty()) {
                index.apply(
                    NoteChange(
                        vault = vault,
                        changed = changed.map(::ChangedNote),
                        removed = removed,
                    ),
                )
            }
        }
    }

    suspend fun renameNote(id: NoteId, newName: String): RelocationOutcome =
        relocate(id) { it.renameNote(id, newName) }

    suspend fun moveNote(id: NoteId, target: FolderPath): RelocationOutcome =
        relocate(id) { it.moveNote(id, target) }

    suspend fun moveNotes(ids: List<NoteId>, target: FolderPath): Map<NoteId, NotePath> {
        val vaultId = ids.firstOrNull()?.vaultId ?: return emptyMap()
        return write(vaultId) { vault, _ -> runRelocation(vault) { it.moveNotes(ids, target) }.path }
    }

    suspend fun restoreLocations(originals: Map<NoteId, NotePath>): Int {
        val vaultId = originals.keys.firstOrNull()?.vaultId ?: return 0
        return write(vaultId) { vault, _ -> runRelocation(vault) { it.restoreLocations(originals) }.path }
    }

    suspend fun renameFolder(path: FolderPath, newName: String): VaultFolder = write(null) { vault, _ ->
        VaultFolder(vault.id, runRelocation(vault) { it.renameFolder(path, newName) }.path)
    }

    suspend fun moveFolder(path: FolderPath, destination: FolderPath): VaultFolder = write(null) { vault, _ ->
        VaultFolder(vault.id, runRelocation(vault) { it.moveFolder(path, destination) }.path)
    }

    suspend fun abandonStalledRelocation(journalId: String) {
        val vault = currentVault(null)
        VaultWriteCoordinator.write(vault) {
            VaultRelocation(vault).abandon(journalId)
            updateStalled(vault.id, null)
        }
    }

    suspend fun recoverPending(vault: Vault, retryStalled: Boolean = true): StalledRelocation? =
        VaultWriteCoordinator.write(vault) {
            recoverPendingLocked(vault, retryStalled)
        }

    private suspend fun relocate(
        id: NoteId,
        operation: (VaultRelocation) -> RelocationResult<NotePath>,
    ): RelocationOutcome = write(id.vaultId) { vault, store ->
        val result = runRelocation(vault, operation)
        val note = store.read(NoteId(vault.id, result.path), requireUtf8 = false).toNote()
        RelocationOutcome(
            note = note,
            linksUpdated = result.linksUpdated,
            linksFailed = result.linksFailed,
        )
    }

    private suspend fun <P> runRelocation(
        vault: Vault,
        operation: (VaultRelocation) -> RelocationResult<P>,
    ): RelocationResult<P> {
        recoverPendingLocked(vault, retryStalled = true)?.let { throw RelocationStalledException(it) }
        val hints = index.linkHints(vault.id)
        val result = try {
            operation(VaultRelocation(vault, linkHints = hints))
        } catch (error: RelocationStalledException) {
            updateStalled(vault.id, error.stalled)
            throw error
        }
        updateStalled(vault.id, null)
        applyRelocationChanges(vault, result.changes)
        return result
    }

    private suspend fun recoverPendingLocked(vault: Vault, retryStalled: Boolean): StalledRelocation? {
        if (!retryStalled) stalledByVault[vault.id]?.let { return it }
        val report = VaultRelocation(vault).recoverPending()
        applyRelocationChanges(vault, report.changes)
        updateStalled(vault.id, report.stalled)
        return report.stalled
    }

    private suspend fun applyRelocationChanges(vault: Vault, changes: RelocationChanges) {
        if (changes.removedNotes.isEmpty() && changes.changedNotes.isEmpty()) return
        val changed = changes.changedNotes.distinct()
        val changedSet = changed.toSet()
        val removed = changes.removedNotes.distinct().filterNot { it in changedSet }
        index.apply(
            NoteChange(
                vault = vault,
                changed = changed.map(::ChangedNote),
                removed = removed,
            ),
        )
    }

    private fun updateStalled(vaultId: VaultId, stalled: StalledRelocation?) {
        if (stalled == null) {
            stalledByVault.remove(vaultId)
        } else {
            stalledByVault[vaultId] = stalled
        }
        _stalledRelocation.value = stalled
    }

    private suspend fun <T> write(expected: VaultId?, block: suspend (Vault, NoteFileStore) -> T): T {
        val vault = currentVault(expected)
        return VaultWriteCoordinator.write(vault) {
            recoverPendingLocked(vault, retryStalled = false)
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
        NoteDocument(
            id = id,
            content = content,
            revision = revision,
            modifiedAt = modifiedAt,
            lineEnding = lineEnding,
        )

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
            lineEnding = lineEnding,
        )
    }
}

sealed interface ImportMarkdownOutcome {
    data class Created(val note: Note) : ImportMarkdownOutcome
    data class AlreadyExists(val existingId: NoteId) : ImportMarkdownOutcome
}

package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class StoredMarkdown(
    val id: NoteId,
    val content: String,
    val sizeBytes: Long,
    val modifiedAt: Instant,
    val revision: NoteRevision,
    val fingerprint: FileFingerprint?,
    val lineEnding: LineEnding = LineEnding.LF,
)

internal class NoteFileStore(private val vault: Vault) {
    private val rules by lazy { VaultPathRules(File(vault.rootPath)) }

    private fun requireVault(id: NoteId): VaultPathRules {
        if (id.vaultId != vault.id) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        return rules
    }

    suspend fun read(id: NoteId, requireUtf8: Boolean = false): StoredMarkdown = withContext(Dispatchers.IO) {
        val rules = requireVault(id)
        val file = rules.noteFile(id.path)
        val bytes = readMarkdownBytes(file)
        val decoded = if (requireUtf8) {
            editableText(bytes)
        } else {
            val raw = bytes.toString(Charsets.UTF_8)
            DecodedMarkdown(normalizeLineEndings(raw), detectLineEnding(raw))
        }
        storedMarkdown(
            root = rules.rootDir,
            file = file,
            bytes = bytes,
            content = decoded.content,
            lineEnding = decoded.lineEnding,
        )
    }

    suspend fun create(
        title: String,
        folder: FolderPath,
        content: String,
        lineEnding: LineEnding = LineEnding.LF,
    ): StoredMarkdown = withContext(Dispatchers.IO) {
        if (content.isEmpty()) {
            val file = rules.newNoteFile(folder, title, fallbackName = UNTITLED_FALLBACK)
            return@withContext storedMarkdown(
                root = rules.rootDir,
                file = file,
                bytes = byteArrayOf(),
                fingerprint = FileFingerprint(0L, file.lastModified()),
                content = "",
                lineEnding = lineEnding,
            )
        }
        val normalized = normalizeLineEndings(content)
        val bytes = markdownBytes(encodeLineEndings(normalized, lineEnding))
        val staged = File.createTempFile(".looma-", ".tmp", rules.rootDir)
        try {
            staged.outputStream().use {
                it.write(bytes)
                it.fd.sync()
            }
            val file = rules.newNoteFile(folder, title, UNTITLED_FALLBACK, staged)
            storedMarkdown(rules.rootDir, file, bytes, file.fingerprint(), normalized, lineEnding)
        } finally {
            staged.delete()
        }
    }

    suspend fun save(
        id: NoteId,
        content: String,
        mode: NoteWriteMode,
        lineEnding: LineEnding = LineEnding.LF,
    ): StoredMarkdown = withContext(Dispatchers.IO) {
        val rules = requireVault(id)
        val file = rules.noteFile(id.path)
        val before = file.fingerprint()
        val current = readMarkdownBytes(file)
        val actualRevision = NoteRevision.of(current)
        if (actualRevision != mode.revision) throw NoteChangedExternallyException(actualRevision)
        val normalized = normalizeLineEndings(content)
        val bytes = markdownBytes(encodeLineEndings(normalized, lineEnding))
        if (mode is NoteWriteMode.Checked) {
            val existing = editableText(current)
            if (normalized == existing.content && lineEnding == existing.lineEnding) {
                return@withContext storedMarkdown(
                    root = rules.rootDir,
                    file = file,
                    bytes = current,
                    fingerprint = verifiedFingerprint(file, before, current),
                    content = normalized,
                    lineEnding = existing.lineEnding,
                )
            }
        }
        if (mode is NoteWriteMode.Overwrite) backupConflictBytes(rules.rootDir, id.path, current)
        val fingerprint = writeBytesAtomically(file, bytes) {
            val observed = if (file.isFile) NoteRevision.of(readMarkdownBytes(file)) else NoteRevision.Unknown
            if (observed != actualRevision) throw NoteChangedExternallyException(observed)
        }
        storedMarkdown(rules.rootDir, file, bytes, fingerprint, normalized, lineEnding)
    }

    suspend fun saveConflictCopy(
        id: NoteId,
        content: String,
        previous: ConflictCopy?,
        lineEnding: LineEnding = LineEnding.LF,
    ): StoredMarkdown =
        withContext(Dispatchers.IO) {
            val rules = requireVault(id)
            val root = rules.rootDir
            val normalized = normalizeLineEndings(content)
            val bytes = markdownBytes(encodeLineEndings(normalized, lineEnding))
            val folder = conflictCopyDirectory(id, rules)
            val target = previous?.let { conflictCopyFile(id, it, root, folder) }
            val current = target?.let(::readConflictCopy)
            if (previous != null && target != null && current == previous.revision) {
                if (NoteRevision.of(bytes) == current) {
                    return@withContext storedMarkdown(root, target, bytes, target.fingerprint(), normalized, lineEnding)
                }
                try {
                    val fingerprint = writeBytesAtomically(target, bytes) {
                        val observed = readConflictCopy(target) ?: NoteRevision.Unknown
                        if (observed != previous.revision) throw NoteChangedExternallyException(observed)
                    }
                    return@withContext storedMarkdown(root, target, bytes, fingerprint, normalized, lineEnding)
                } catch (_: NoteChangedExternallyException) {
                }
            }
            val noteName = File(id.path.relativePath).nameWithoutExtension
            val file = createConflictFile(folder, noteName, bytes, avoid = target)
            storedMarkdown(root, file, bytes, file.fingerprint(), normalized, lineEnding)
        }

    suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy): Boolean = withContext(Dispatchers.IO) {
        val rules = requireVault(id)
        val folder = conflictCopyDirectory(id, rules)
        val target = conflictCopyFile(id, copy, rules.rootDir, folder) ?: return@withContext false
        val current = readConflictCopy(target) ?: return@withContext false
        current == copy.revision && Files.deleteIfExists(target.toPath())
    }

    suspend fun discard(id: NoteId, expectedRevision: NoteRevision) = withContext(Dispatchers.IO) {
        val rules = requireVault(id)
        val file = rules.noteFile(id.path)
        val actual = NoteRevision.of(readMarkdownBytes(file))
        if (actual != expectedRevision) throw NoteChangedExternallyException(actual)
        if (!file.delete()) throw VaultFileException(VaultFileFailure.IO)
    }

    suspend fun trash(id: NoteId): TrashedNote = withContext(Dispatchers.IO) {
        val rules = requireVault(id)
        val record = rules.trash(rules.noteFile(id.path))
        TrashedNote(record.trashId, record.originalPath, record.deletedAt)
    }

    suspend fun trashNotes(
        ids: List<NoteId>,
        onTrashed: (TrashedNote) -> Unit = {},
        ensureActive: () -> Unit = {},
    ): TrashNotesOutcome {
        if (ids.isEmpty()) return TrashNotesOutcome(emptyList(), 0)
        return withContext(Dispatchers.IO) {
            val trashed = mutableListOf<TrashedNote>()
            var failed = 0
            for (id in ids) {
                currentCoroutineContext().ensureActive()
                ensureActive()
                try {
                    val rules = requireVault(id)
                    val record = rules.trash(rules.noteFile(id.path))
                    val note = TrashedNote(record.trashId, record.originalPath, record.deletedAt)
                    trashed += note
                    onTrashed(note)
                } catch (_: IOException) {
                    failed++
                }
            }
            TrashNotesOutcome(trashed, failed)
        }
    }

    suspend fun trashed(): List<TrashedNote> = withContext(Dispatchers.IO) {
        rules.trashed().map { record ->
            TrashedNote(record.trashId, record.originalPath, record.deletedAt)
        }
    }

    suspend fun restoreTrashed(trashIds: List<String>): TrashRestoreOutcome = withContext(Dispatchers.IO) {
        val (restored, outcome) = bulkOverTrash(rules, trashIds) { record ->
            rules.restore(record)
            NoteId(vault.id, record.originalPath)
        }
        TrashRestoreOutcome(restored, outcome)
    }

    suspend fun deleteTrashed(trashIds: List<String>): TrashBulkOutcome = withContext(Dispatchers.IO) {
        bulkOverTrash(rules, trashIds) { record -> rules.deletePermanently(record) }.second
    }

    suspend fun trashIf(path: NotePath, condition: (File) -> Boolean): ExternalTrashResult =
        withContext(Dispatchers.IO) {
            val file = try {
                rules.noteFile(path)
            } catch (error: VaultFileException) {
                if (error.failure == VaultFileFailure.NOT_FOUND) return@withContext ExternalTrashResult.Missing
                throw error
            }
            if (!condition(file)) return@withContext ExternalTrashResult.Skipped
            rules.trash(file)
            ExternalTrashResult.Trashed
        }

    private fun <T> bulkOverTrash(
        rules: VaultPathRules,
        trashIds: List<String>,
        action: (TrashRecord) -> T,
    ): Pair<List<T>, TrashBulkOutcome> {
        val records = rules.trashed().associateBy { it.trashId }
        val results = mutableListOf<T>()
        var failed = 0
        for (trashId in trashIds) {
            val record = records[trashId]
            if (record == null) {
                failed++
                continue
            }
            try {
                results += action(record)
            } catch (_: IOException) {
                failed++
            }
        }
        return results to TrashBulkOutcome(results.size, failed)
    }

    private fun conflictCopyDirectory(id: NoteId, rules: VaultPathRules): File {
        val folderPath = id.path.relativePath.substringBeforeLast('/', missingDelimiterValue = "")
        return rules.folderDirectory(FolderPath(folderPath))
    }

    private fun conflictCopyFile(id: NoteId, copy: ConflictCopy, root: File, folder: File): File? {
        if (copy.id.vaultId != id.vaultId || copy.id == id) return null
        val file = File(root, copy.id.path.relativePath)
        return file.takeIf { it.parentFile == folder && it.extension.equals("md", ignoreCase = true) }
    }

    private fun readConflictCopy(file: File): NoteRevision? = try {
        if (file.canonicalFile == file && Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) {
            file.inputStream().buffered().use(NoteRevision::of)
        } else {
            null
        }
    } catch (_: IOException) {
        null
    }

    private fun backupConflictBytes(root: File, path: NotePath, bytes: ByteArray): File {
        try {
            val mirroredNote = File(File(root, CONFLICT_DIRECTORY), path.relativePath)
            val directory = checkNotNull(mirroredNote.parentFile)
            if (!isSafeConflictDirectory(root, directory)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
            ensureDirectory(directory)
            val timestamp = LocalDateTime.now().format(CONFLICT_TIMESTAMP)
            val file = generateSequence(1) { it + 1 }
                .map { copy -> File(directory, conflictBackupName(mirroredNote.nameWithoutExtension, timestamp, copy)) }
                .first { !Files.exists(it.toPath(), NOFOLLOW_LINKS) }
            writeBytesAtomically(file, bytes) {
                if (!isSafeConflictDirectory(root, directory) || Files.exists(file.toPath(), NOFOLLOW_LINKS)) {
                    throw VaultFileException(VaultFileFailure.ALREADY_EXISTS)
                }
            }
            return file
        } catch (failure: IOException) {
            throw NoteBackupFailedException(failure)
        }
    }

    private fun createConflictFile(folder: File, noteName: String, bytes: ByteArray, avoid: File? = null): File {
        if (Files.isSymbolicLink(folder.toPath()) ||
            !folder.canonicalFile.path.equals(folder.absoluteFile.path, ignoreCase = true)
        ) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        ensureDirectory(folder)
        val timestamp = LocalDateTime.now().format(CONFLICT_TIMESTAMP)
        for (copy in generateSequence(1) { it + 1 }) {
            val file = File(folder, conflictBackupName(noteName, timestamp, copy))
            if (file == avoid) continue
            val channel = try {
                FileChannel.open(file.toPath(), CREATE_NEW, WRITE)
            } catch (_: FileAlreadyExistsException) {
                continue
            }
            channel.use {
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) it.write(buffer)
                it.force(true)
            }
            return file
        }
        error("Conflict filename sequence ended")
    }

    private fun conflictBackupName(noteName: String, timestamp: String, copy: Int): String {
        val suffix = if (copy == 1) " (conflicted copy $timestamp).md" else " (conflicted copy $timestamp) $copy.md"
        val stemBudget = MAX_FILENAME_BYTES - suffix.toByteArray(Charsets.UTF_8).size
        return noteName.takeUtf8Bytes(stemBudget).trimEnd() + suffix
    }

    private fun String.takeUtf8Bytes(maxBytes: Int): String {
        var bytes = 0
        var end = 0
        while (end < length) {
            val codePoint = codePointAt(end)
            val size = when {
                codePoint < 0x80 -> 1
                codePoint < 0x800 -> 2
                codePoint < 0x10000 -> 3
                else -> 4
            }
            if (bytes + size > maxBytes) break
            bytes += size
            end += Character.charCount(codePoint)
        }
        return substring(0, end)
    }

    private fun verifiedFingerprint(file: File, before: FileFingerprint, bytes: ByteArray): FileFingerprint? =
        before.takeIf { it.sizeBytes == bytes.size.toLong() && it == file.fingerprint() }

    private fun storedMarkdown(
        root: File,
        file: File,
        bytes: ByteArray,
        fingerprint: FileFingerprint? = null,
        content: String = normalizeLineEndings(bytes.toString(Charsets.UTF_8)),
        lineEnding: LineEnding = LineEnding.LF,
    ): StoredMarkdown = StoredMarkdown(
        id = NoteId(vault.id, NotePath(file.relativeTo(root).invariantSeparatorsPath)),
        content = content,
        sizeBytes = bytes.size.toLong(),
        modifiedAt = Instant.ofEpochMilli(fingerprint?.modifiedAtMillis ?: file.lastModified()),
        revision = NoteRevision.of(bytes),
        fingerprint = fingerprint,
        lineEnding = lineEnding,
    )

    private fun ensureDirectory(directory: File) {
        if (!directory.isDirectory && !directory.mkdirs()) throw VaultFileException(VaultFileFailure.IO)
    }

    private fun isSafeConflictDirectory(root: File, directory: File): Boolean =
        !Files.isSymbolicLink(directory.toPath()) &&
            directory.canonicalFile.path.equals(directory.absoluteFile.path, ignoreCase = true) &&
            directory.canonicalFile.toPath().startsWith(root.toPath())

    private companion object {
        const val UNTITLED_FALLBACK = "Untitled"
        const val CONFLICT_DIRECTORY = ".looma/conflicts"
        const val MAX_FILENAME_BYTES = 255
        val CONFLICT_TIMESTAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss")
    }
}

private data class DecodedMarkdown(
    val content: String,
    val lineEnding: LineEnding,
)

private fun editableText(bytes: ByteArray): DecodedMarkdown = try {
    val raw = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    DecodedMarkdown(normalizeLineEndings(raw), detectLineEnding(raw))
} catch (_: CharacterCodingException) {
    throw UnsupportedNoteEncoding(bytes.toString(Charsets.UTF_8))
}

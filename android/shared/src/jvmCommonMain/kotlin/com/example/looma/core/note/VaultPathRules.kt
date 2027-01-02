package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.removeMarkdownSuffix
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.time.Instant
import java.util.Properties
import java.util.UUID

internal data class TrashRecord(
    val trashId: String,
    val originalPath: NotePath,
    val deletedAt: Instant,
    val file: File,
    val metaFile: File,
)

internal data class FolderTrashResult(
    val records: List<TrashRecord>,
    val failed: Int,
    val directoryRemoved: Boolean,
)

internal class VaultPathRules(
    root: File,
    private val maxPathLength: Int? = defaultMaxPathLength(),
) {
    val rootDir: File = root.canonicalFile

    init {
        if (!rootDir.isDirectory) throw VaultFileException(VaultFileFailure.NOT_FOUND)
    }

    fun noteFile(path: NotePath): File {
        val file = resolveNotePath(path)
        if (!file.isFile) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        return file
    }

    fun folderDirectory(path: FolderPath): File {
        if (path.relativePath.isEmpty()) return rootDir
        return resolveChild(path.relativePath)
    }

    fun attachmentFile(relativePath: String): File = resolveChild(relativePath)

    fun ensureFolder(path: FolderPath): File {
        val directory = folderDirectory(path)
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw VaultFileException(VaultFileFailure.IO)
        }
        return directory
    }

    fun newNoteFile(folder: FolderPath, title: String, fallbackName: String, staged: File? = null): File {
        val directory = ensureFolder(folder)
        val base = safeFilename(title, fallbackName)
        for (index in 0..MAX_DUPLICATES) {
            val name = if (index == 0) "$base$MARKDOWN_SUFFIX" else "$base ($index)$MARKDOWN_SUFFIX"
            val candidate = File(directory, name).canonicalFile
            if (!candidate.isInside(rootDir)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
            if (staged == null) {
                if (candidate.createNewFile()) return candidate
            } else {
                try {
                    moveAtomicallyWithRetry(staged.toPath(), candidate.toPath(), replaceExisting = false)
                    return candidate
                } catch (_: FileAlreadyExistsException) {
                    continue
                }
            }
        }
        throw VaultFileException(VaultFileFailure.NAME_TAKEN)
    }

    fun createFolder(parent: FolderPath, name: String): File {
        val parentDir = folderDirectory(parent)
        if (!parentDir.isDirectory) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        val candidate = File(parentDir, validateName(name)).canonicalFile
        if (!candidate.isInside(rootDir) || candidate == rootDir) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        if (candidate.exists()) throw VaultFileException(VaultFileFailure.NAME_TAKEN)
        if (!candidate.mkdir()) throw VaultFileException(VaultFileFailure.IO)
        return candidate
    }

    fun renameDestination(note: File, newName: String): File {
        val parent = (note.parentFile ?: rootDir).canonicalFile
        val destination = File(parent, "${validateName(newName)}$MARKDOWN_SUFFIX")
        if (!destination.isInside(rootDir)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        if (destination.name == note.name && parent.path == note.parentFile?.canonicalFile?.path) {
            return note
        }
        if (destination.exists() && !isSameInode(note, destination)) {
            throw VaultFileException(VaultFileFailure.NAME_TAKEN)
        }
        return destination
    }

    fun moveDestination(note: File, target: FolderPath, reserved: Set<String> = emptySet()): File {
        val directory = folderDirectory(target)
        if (directory.exists() && !directory.isDirectory) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        if (directory.path == note.parentFile?.path) return note
        return uniqueIn(directory, note.name, reserved)
    }

    fun renameFolderDestination(path: FolderPath, newName: String): File {
        val directory = folderDirectory(path)
        if (directory == rootDir) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        if (!directory.isDirectory) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        val parent = (directory.parentFile ?: throw VaultFileException(VaultFileFailure.INVALID_PATH)).canonicalFile
        val destination = File(parent, validateName(newName))
        if (!destination.isInside(rootDir) || destination.canonicalFile == rootDir) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        if (destination.name == directory.name && parent.path == directory.parentFile?.canonicalFile?.path) {
            return directory
        }
        if (destination.exists() && !isSameInode(directory, destination)) {
            throw VaultFileException(VaultFileFailure.NAME_TAKEN)
        }
        return destination
    }

    fun moveFolderDestination(path: FolderPath, destination: FolderPath): File {
        val source = folderDirectory(path)
        if (source == rootDir) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        if (!source.isDirectory) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        val target = folderDirectory(destination)
        if (!target.isDirectory) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        if (target == source.parentFile) return source
        if (target.toPath().startsWith(source.toPath())) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        val moved = File(target, source.name).canonicalFile
        if (!moved.isInside(rootDir) || moved == rootDir) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        if (moved.exists()) throw VaultFileException(VaultFileFailure.NAME_TAKEN)
        return moved
    }

    fun folderNotePaths(path: FolderPath): List<NotePath> {
        val files = mutableListOf<File>()
        collectNotes(directoryForDeletion(path), files)
        return files.map { NotePath(it.relativeTo(rootDir).invariantSeparatorsPath) }
    }

    fun trashFolder(path: FolderPath, expected: List<NotePath>? = null): FolderTrashResult {
        val directory = directoryForDeletion(path)
        val notes = mutableListOf<File>()
        collectNotes(directory, notes)
        if (expected != null && notes.map { NotePath(it.relativeTo(rootDir).invariantSeparatorsPath) } != expected) {
            throw VaultFileException(VaultFileFailure.IO)
        }
        val records = mutableListOf<TrashRecord>()
        var failed = 0
        for (note in notes) {
            try {
                records += trash(note)
            } catch (_: IOException) {
                failed++
            }
        }
        deleteEmptyDirectories(directory)
        return FolderTrashResult(records, failed, !directory.exists())
    }

    fun deleteEmptyFolder(path: FolderPath): Boolean {
        val directory = directoryForDeletion(path)
        return directory.list()?.isEmpty() == true && directory.delete()
    }

    fun trash(note: File, deletedAt: Instant = Instant.now()): TrashRecord {
        val trashDir = trashDirectory(create = true)
        val trashId = UUID.randomUUID().toString()
        val trashFile = File(trashDir, "$trashId$MARKDOWN_SUFFIX")
        val metaFile = File(trashDir, "$trashId$META_SUFFIX")
        val originalPath = NotePath(note.relativeTo(rootDir).invariantSeparatorsPath)
        writeProperties(
            metaFile,
            Properties().apply {
                setProperty(KEY_ORIGINAL_PATH, originalPath.relativePath)
                setProperty(KEY_DELETED_AT, deletedAt.toEpochMilli().toString())
            },
        )
        try {
            moveAtomicallyWithRetry(note.toPath(), trashFile.toPath(), replaceExisting = true)
        } catch (e: IOException) {
            metaFile.delete()
            throw VaultFileException(VaultFileFailure.IO, e)
        }
        return TrashRecord(trashId, originalPath, deletedAt, trashFile, metaFile)
    }

    fun trashed(): List<TrashRecord> {
        val trashDir = trashDirectory(create = false) ?: return emptyList()
        return trashDir.listFiles().orEmpty()
            .asSequence()
            .filter { !Files.isSymbolicLink(it.toPath()) && it.isFile && it.extension == "properties" && it.isInside(rootDir) }
            .mapNotNull { meta -> readTrashRecord(trashDir, meta) }
            .sortedByDescending { it.deletedAt }
            .toList()
    }

    fun trashRecord(trashId: String): TrashRecord? {
        if (!UUID_PATTERN.matches(trashId)) return null
        val trashDir = trashDirectory(create = false) ?: return null
        val metaFile = File(trashDir, "$trashId$META_SUFFIX")
        if (Files.isSymbolicLink(metaFile.toPath()) || !metaFile.isFile || !metaFile.isInside(rootDir)) return null
        return readTrashRecord(trashDir, metaFile)
    }

    fun restore(record: TrashRecord): File {
        if (Files.isSymbolicLink(record.file.toPath()) || Files.isSymbolicLink(record.metaFile.toPath())) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        val destination = resolveNotePath(record.originalPath)
        if (destination.exists()) throw VaultFileException(VaultFileFailure.RESTORE_CONFLICT)
        destination.parentFile?.let { parent ->
            if (!parent.isDirectory && !parent.mkdirs()) throw VaultFileException(VaultFileFailure.IO)
        }
        try {
            moveAtomicallyWithRetry(record.file.toPath(), destination.toPath(), replaceExisting = false)
        } catch (error: FileAlreadyExistsException) {
            throw VaultFileException(VaultFileFailure.RESTORE_CONFLICT, error)
        } catch (error: IOException) {
            throw VaultFileException(VaultFileFailure.IO, error)
        }
        record.metaFile.delete()
        return destination
    }

    fun deletePermanently(record: TrashRecord) {
        if (!record.file.delete()) throw VaultFileException(VaultFileFailure.IO)
        record.metaFile.delete()
    }

    private fun resolveNotePath(path: NotePath): File {
        if (!path.relativePath.endsWith(MARKDOWN_SUFFIX, ignoreCase = true)) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        return resolveChild(path.relativePath)
    }

    private fun resolveChild(relative: String): File {
        if (relative.isBlank() || relative.startsWith('/') || '\\' in relative) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        val invalidSegment = relative.split('/').any {
            it.isBlank() ||
                it == "." ||
                it == ".." ||
                it.startsWith('.') ||
                hasTrailingSpaceOrDot(it) ||
                isWindowsReservedDeviceName(it)
        }
        if (invalidSegment) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        val resolved = File(rootDir, relative).canonicalFile
        if (resolved == rootDir || !resolved.isInside(rootDir)) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        if (maxPathLength != null && resolved.path.length > maxPathLength) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        return resolved
    }

    private fun directoryForDeletion(path: FolderPath): File {
        val directory = folderDirectory(path)
        if (directory == rootDir) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        if (directory != File(rootDir, path.relativePath)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        if (!Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS)) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        return directory
    }

    private fun collectNotes(directory: File, into: MutableList<File>) {
        val children = directory.listFiles() ?: throw VaultFileException(VaultFileFailure.IO)
        children.sortedBy { it.name }.forEach { child ->
            if (Files.isSymbolicLink(child.toPath())) return@forEach
            if (child.isDirectory) {
                if (child.name.startsWith('.') || !child.isInside(rootDir)) return@forEach
                collectNotes(child, into)
            } else if (child.isFile && child.extension.equals("md", ignoreCase = true) && child.isInside(rootDir)) {
                into += child
            }
        }
    }

    private fun deleteEmptyDirectories(directory: File) {
        directory.listFiles().orEmpty()
            .filter { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) && !it.name.startsWith('.') }
            .forEach(::deleteEmptyDirectories)
        val remaining = directory.listFiles() ?: return
        if (remaining.isEmpty()) directory.delete()
    }

    private fun readTrashRecord(trashDir: File, metaFile: File): TrashRecord? = runCatching {
        if (Files.isSymbolicLink(metaFile.toPath())) return@runCatching null
        val trashId = metaFile.nameWithoutExtension
        if (!UUID_PATTERN.matches(trashId)) return@runCatching null
        val file = File(trashDir, "$trashId$MARKDOWN_SUFFIX")
        if (Files.isSymbolicLink(file.toPath()) || !file.isFile || !file.isInside(rootDir)) return@runCatching null
        val properties = Properties().apply { metaFile.inputStream().use { load(it) } }
        val original = properties.getProperty(KEY_ORIGINAL_PATH) ?: return@runCatching null
        val deletedAt = properties.getProperty(KEY_DELETED_AT)?.toLongOrNull() ?: return@runCatching null
        val originalPath = NotePath(original)
        resolveNotePath(originalPath)
        TrashRecord(trashId, originalPath, Instant.ofEpochMilli(deletedAt), file, metaFile)
    }.getOrNull()

    private fun trashDirectory(create: Boolean): File? {
        val directory = File(rootDir, TRASH_DIRECTORY).canonicalFile
        if (!directory.isInside(rootDir)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        if (directory.isDirectory) return directory
        if (!create) return null
        if (!directory.mkdirs()) throw VaultFileException(VaultFileFailure.IO)
        return directory
    }

    private fun writeProperties(file: File, data: Properties) {
        val temp = File(file.parentFile, "${file.name}.tmp")
        try {
            temp.outputStream().use { data.store(it, "Looma trash metadata") }
            moveAtomicallyWithRetry(temp.toPath(), file.toPath(), replaceExisting = true)
        } catch (e: IOException) {
            temp.delete()
            throw VaultFileException(VaultFileFailure.IO, e)
        }
    }

    private fun isSameInode(a: File, b: File): Boolean =
        a.exists() && b.exists() && runCatching { Files.isSameFile(a.toPath(), b.toPath()) }.getOrDefault(false)

    private fun uniqueIn(directory: File, filename: String, reserved: Set<String>): File {
        val base = filename.removeMarkdownSuffix()
        for (index in 0..MAX_DUPLICATES) {
            val name = if (index == 0) "$base$MARKDOWN_SUFFIX" else "$base ($index)$MARKDOWN_SUFFIX"
            val candidate = File(directory, name).canonicalFile
            if (!candidate.isInside(rootDir)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
            if (!candidate.exists() && name.lowercase() !in reserved) return candidate
        }
        throw VaultFileException(VaultFileFailure.NAME_TAKEN)
    }

    private fun validateName(raw: String): String {
        val trimmed = raw.trim().removeMarkdownSuffix()
        if (trimmed.startsWith('.')) {
            throw VaultFileException(VaultFileFailure.INVALID_NAME)
        }
        val name = trimmed.trimEnd(' ', '.')
        if (name.isEmpty() || name == "." || name == "..") {
            throw VaultFileException(VaultFileFailure.INVALID_NAME)
        }
        if (name.length > MAX_NAME_LENGTH ||
            name.any { it in FORBIDDEN_CHARS || it.isISOControl() } ||
            isWindowsReservedDeviceName(name)
        ) {
            throw VaultFileException(VaultFileFailure.INVALID_NAME)
        }
        return name
    }

    companion object {
        const val MARKDOWN_SUFFIX = ".md"
        const val MAX_NAME_LENGTH = 72
        private const val TRASH_DIRECTORY = ".looma/trash"
        private const val META_SUFFIX = ".properties"
        private const val MAX_DUPLICATES = 999
        private const val KEY_ORIGINAL_PATH = "originalPath"
        private const val KEY_DELETED_AT = "deletedAt"
        private const val FORBIDDEN_CHARS = "\\/:*?\"<>|"
        private val UUID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    }
}

internal fun safeFilename(raw: String, fallback: String): String {
    val sanitized = raw.trim()
        .removeMarkdownSuffix()
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim(' ', '.')
        .take(VaultPathRules.MAX_NAME_LENGTH)
        .trimEnd(' ', '.')
    val candidate = sanitized.ifBlank { fallback }
    return if (isWindowsReservedDeviceName(candidate)) {
        "_$candidate".take(VaultPathRules.MAX_NAME_LENGTH).trimEnd(' ', '.')
    } else {
        candidate
    }
}

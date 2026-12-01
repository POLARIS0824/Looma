package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.removeMarkdownSuffix
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files

internal class VaultPathRules(root: File) {
    val rootDir: File = root.canonicalFile

    init {
        if (!rootDir.isDirectory) throw VaultFileException(VaultFileFailure.NOT_FOUND)
    }

    fun noteFile(path: NotePath): File {
        val raw = path.relativePath
        if (raw.isBlank() || raw.startsWith('/') || '\\' in raw) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        if (raw.split('/').any { it.isBlank() || it == "." || it == ".." }) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        if (!raw.endsWith(MARKDOWN_SUFFIX, ignoreCase = true)) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        val file = File(rootDir, raw).canonicalFile
        if (file == rootDir || !isInside(file)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        if (!file.isFile) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        return file
    }

    fun folderDirectory(path: FolderPath): File {
        val relative = path.relativePath
        if (relative.isEmpty()) return rootDir
        if (relative.startsWith('/') || '\\' in relative) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        if (relative.split('/').any { it.isBlank() || it == "." || it == ".." || it.startsWith('.') }) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        val directory = File(rootDir, relative).canonicalFile
        if (directory == rootDir || !isInside(directory)) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        return directory
    }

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
            if (!isInside(candidate)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
            if (staged == null) {
                if (candidate.createNewFile()) return candidate
            } else {
                try {
                    Files.move(staged.toPath(), candidate.toPath())
                    return candidate
                } catch (_: FileAlreadyExistsException) {
                    continue
                }
            }
        }
        throw VaultFileException(VaultFileFailure.NAME_TAKEN)
    }

    fun isInside(candidate: File): Boolean =
        candidate.canonicalFile.toPath().startsWith(rootDir.toPath())

    companion object {
        const val MARKDOWN_SUFFIX = ".md"
        private const val MAX_NAME_LENGTH = 72
        private const val MAX_DUPLICATES = 999
    }
}

internal fun safeFilename(raw: String, fallback: String): String {
    val name = raw.trim()
        .removeMarkdownSuffix()
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim(' ', '.')
        .take(72)
    return name.ifBlank { fallback }
}

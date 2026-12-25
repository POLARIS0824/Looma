package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.BasicFileAttributes
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

const val MAX_MARKDOWN_BYTES = 2L * 1024 * 1024

class NoteTooLargeException(name: String, val maxBytes: Long) :
    IOException("file is too large: $name (limit $maxBytes bytes)")

data class FileFingerprint(
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
)

fun File.fingerprint(): FileFingerprint = FileFingerprint(length(), lastModified())

fun BasicFileAttributes.fingerprint(): FileFingerprint =
    FileFingerprint(size(), lastModifiedTime().toMillis())

data class VaultTree(
    val notes: Map<NotePath, FileFingerprint>,
    val folders: List<VaultFolder>,
    val complete: Boolean,
)

sealed interface StableRead {
    data class Read(val text: String, val fingerprint: FileFingerprint) : StableRead
    data object Missing : StableRead
    data object Changed : StableRead
    data object Unreadable : StableRead
}

open class NoteFiles {
    /**
     * BFS Scan
     */
    open suspend fun scan(vault: Vault): VaultTree {
        val rootDir = File(vault.rootPath).canonicalFile
        val folders = mutableListOf<VaultFolder>()
        val notes = LinkedHashMap<NotePath, FileFingerprint>()
        var complete = true

        val pending = ArrayDeque<Pair<File, Int>>()
        pending += rootDir to 0
        while (pending.isNotEmpty()) {
            coroutineContext.ensureActive()
            val (directory, depth) = pending.removeFirst()
            val children = directory.listFiles()
            if (children == null) {
                complete = false
                continue
            }
            for (child in children) {
                coroutineContext.ensureActive()
                val attributes = try {
                    Files.readAttributes(child.toPath(), BasicFileAttributes::class.java)
                } catch (_: NoSuchFileException) {
                    continue
                } catch (_: IOException) {
                    complete = false
                    continue
                }
                if (attributes.isDirectory) {
                    // 过滤隐藏目录
                    if (child.name.startsWith('.') || !child.isInside(rootDir)) continue
                    val path = FolderPath(child.relativeTo(rootDir).invariantSeparatorsPath)
                    folders += VaultFolder(vaultId = vault.id, path = path)
                    if (depth + 1 < MAX_DEPTH) {
                        pending += child to depth + 1
                    } else {
                        complete = false
                    }
                    continue
                }
                // 只收集 md 文件
                if (!attributes.isRegularFile || !child.extension.equals("md", ignoreCase = true)) continue
                if (!child.isInside(rootDir)) continue
                val path = NotePath(child.relativeTo(rootDir).invariantSeparatorsPath)
                notes[path] = attributes.fingerprint()
            }
        }
        return VaultTree(
            notes = notes,
            folders = folders.sortedBy { it.path.relativePath.lowercase() },
            complete = complete,
        )
    }

    /**
     * 解决读取过程中文件被外部程序或同步工具并发修改的问题
     */
    open suspend fun readStable(vault: Vault, path: NotePath, expected: FileFingerprint): StableRead =
        readStable(File(vault.rootPath).canonicalFile, path, expected)

    open suspend fun readStable(rootDir: File, path: NotePath, expected: FileFingerprint): StableRead {
        val file = File(rootDir, path.relativePath)
        var fingerprint = expected
        repeat(MAX_READ_ATTEMPTS) {
            coroutineContext.ensureActive()
            try {
                val text = readMarkdownBytes(file).toString(Charsets.UTF_8)
                val attributes = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
                if (!attributes.isRegularFile) return StableRead.Unreadable
                val current = attributes.fingerprint()
                if (current != fingerprint) {
                    fingerprint = current
                    return@repeat
                }
                return StableRead.Read(text, current)
            } catch (e: CancellationException) {
                throw e
            } catch (_: NoSuchFileException) {
                return StableRead.Missing
            } catch (_: FileNotFoundException) {
                return if (!Files.exists(file.toPath())) StableRead.Missing else StableRead.Unreadable
            } catch (_: Exception) {
                return if (!Files.exists(file.toPath())) StableRead.Missing else StableRead.Unreadable
            }
        }
        return StableRead.Changed
    }

    private companion object {
        const val MAX_DEPTH = 40
        const val MAX_READ_ATTEMPTS = 3
    }
}

internal fun File.isInside(rootDir: File): Boolean = runCatching {
    canonicalFile.toPath().startsWith(rootDir.toPath())
}.getOrDefault(false)

internal fun readMarkdownBytes(file: File): ByteArray = readBytesBounded(file, MAX_MARKDOWN_BYTES)

internal fun markdownBytes(text: String): ByteArray = text.toByteArray(Charsets.UTF_8).also {
    if (it.size > MAX_MARKDOWN_BYTES) throw NoteTooLargeException("note", MAX_MARKDOWN_BYTES)
}

internal fun writeBytesAtomically(
    file: File,
    bytes: ByteArray,
    beforeReplace: () -> Unit = {},
): FileFingerprint {
    val destination = file.absoluteFile.toPath()
    val temporary = Files.createTempFile(destination.parent, ".looma-", ".tmp")
    try {
        FileOutputStream(temporary.toFile()).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        val fingerprint = FileFingerprint(bytes.size.toLong(), temporary.toFile().lastModified())
        beforeReplace()
        Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING)
        return try {
            val attributes = Files.readAttributes(destination, BasicFileAttributes::class.java)
            if (attributes.isRegularFile && attributes.size() == bytes.size.toLong()) {
                attributes.fingerprint()
            } else {
                fingerprint
            }
        } catch (_: IOException) {
            fingerprint
        }
    } catch (failure: Exception) {
        try {
            Files.deleteIfExists(temporary)
        } catch (cleanupFailure: Exception) {
            failure.addSuppressed(cleanupFailure)
        }
        throw failure
    }
}

internal fun readBytesBounded(file: File, maxBytes: Long): ByteArray {
    val knownLength = file.length()
    if (knownLength > maxBytes) throw NoteTooLargeException(file.name, maxBytes)
    return file.inputStream().use { input ->
        val initialCapacity = knownLength.coerceIn(32L, DEFAULT_BUFFER_SIZE.toLong() * 8).toInt()
        val output = ByteArrayOutputStream(initialCapacity)
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), maxBytes - total + 1).toInt())
            if (count == -1) break
            total += count
            if (total > maxBytes) throw NoteTooLargeException(file.name, maxBytes)
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }
}
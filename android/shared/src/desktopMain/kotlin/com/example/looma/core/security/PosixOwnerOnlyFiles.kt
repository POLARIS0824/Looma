package com.example.looma.core.security

import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions

object PosixOwnerOnlyFiles {
    val OWNER_ONLY_DIR_PERMISSIONS: Set<PosixFilePermission> =
        PosixFilePermissions.fromString("rwx------")

    val OWNER_ONLY_FILE_PERMISSIONS: Set<PosixFilePermission> =
        PosixFilePermissions.fromString("rw-------")

    private const val MOVE_MAX_ATTEMPTS = 5
    private const val MOVE_INITIAL_DELAY_MS = 20L

    fun isPosixFileSystem(path: Path): Boolean =
        Files.getFileAttributeView(path, PosixFileAttributeView::class.java) != null

    fun ensureOwnerOnlyDirectory(directory: File) {
        ensureOwnerOnlyDirectory(directory.toPath())
    }

    fun ensureOwnerOnlyDirectory(directory: Path) {
        val posix = isPosixFileSystem(directory)
        if (posix) {
            try {
                Files.createDirectories(
                    directory,
                    PosixFilePermissions.asFileAttribute(OWNER_ONLY_DIR_PERMISSIONS),
                )
            } catch (error: UnsupportedOperationException) {
                throw IOException("POSIX permissions unsupported while creating directory: $directory", error)
            } catch (error: SecurityException) {
                throw IOException("Security error while creating directory: $directory", error)
            }
            if (!Files.isDirectory(directory)) {
                throw IOException("Expected directory at: $directory")
            }
            enforcePosixPermissions(directory, OWNER_ONLY_DIR_PERMISSIONS, "directory")
        } else {
            Files.createDirectories(directory)
            if (!Files.isDirectory(directory)) {
                throw IOException("Expected directory at: $directory")
            }
        }
    }

    fun ensureOwnerOnlyFilePermissions(file: File) {
        ensureOwnerOnlyFilePermissions(file.toPath())
    }

    fun ensureOwnerOnlyFilePermissions(path: Path) {
        if (!isPosixFileSystem(path)) return
        enforcePosixPermissions(path, OWNER_ONLY_FILE_PERMISSIONS, "file")
    }

    fun writeAtomicallyOwnerOnly(
        targetFile: File,
        bytes: ByteArray,
        tempPrefix: String = ".${targetFile.name}.",
    ) {
        writeAtomicallyOwnerOnly(targetFile.toPath(), bytes, tempPrefix)
    }

    fun writeAtomicallyOwnerOnly(
        targetPath: Path,
        bytes: ByteArray,
        tempPrefix: String = ".${targetPath.fileName}.",
    ) {
        val absoluteTarget = targetPath.toAbsolutePath()
        val parent = absoluteTarget.parent
            ?: throw IOException("Target path has no parent directory: $targetPath")
        ensureOwnerOnlyDirectory(parent)

        val posix = isPosixFileSystem(parent)
        val safePrefix = if (tempPrefix.length >= 3) tempPrefix else "tmp$tempPrefix"
        val tempPath = if (posix) {
            try {
                Files.createTempFile(
                    parent,
                    safePrefix,
                    ".tmp",
                    PosixFilePermissions.asFileAttribute(OWNER_ONLY_FILE_PERMISSIONS),
                )
            } catch (error: UnsupportedOperationException) {
                throw IOException("POSIX permissions unsupported while creating temp file in: $parent", error)
            } catch (error: SecurityException) {
                throw IOException("Security error while creating temp file in: $parent", error)
            }
        } else {
            Files.createTempFile(parent, safePrefix, ".tmp")
        }

        var moved = false
        try {
            Files.write(
                tempPath,
                bytes,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING,
            )
            if (posix) {
                enforcePosixPermissions(tempPath, OWNER_ONLY_FILE_PERMISSIONS, "file")
            }
            moveAtomicallyWithFallback(tempPath, absoluteTarget)
            moved = true
            if (posix) {
                enforcePosixPermissions(absoluteTarget, OWNER_ONLY_FILE_PERMISSIONS, "file")
            }
        } finally {
            if (!moved) {
                runCatching { Files.deleteIfExists(tempPath) }
            }
        }
    }

    private fun enforcePosixPermissions(
        path: Path,
        expected: Set<PosixFilePermission>,
        kind: String,
    ) {
        try {
            val current = Files.getPosixFilePermissions(path)
            if (current != expected) {
                Files.setPosixFilePermissions(path, expected)
            }
            val verified = Files.getPosixFilePermissions(path)
            if (verified != expected) {
                throw IOException(
                    "Failed to enforce owner-only permissions on $kind: $path (actual=$verified)",
                )
            }
        } catch (error: IOException) {
            throw error
        } catch (error: UnsupportedOperationException) {
            throw IOException("Failed to enforce owner-only permissions on $kind: $path", error)
        } catch (error: SecurityException) {
            throw IOException("Failed to enforce owner-only permissions on $kind: $path", error)
        }
    }

    private fun moveAtomicallyWithFallback(source: Path, target: Path) {
        var delayMs = MOVE_INITIAL_DELAY_MS
        var lastAccessDenied: AccessDeniedException? = null
        for (attempt in 1..MOVE_MAX_ATTEMPTS) {
            try {
                try {
                    Files.move(
                        source,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(
                        source,
                        target,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
                return
            } catch (error: AccessDeniedException) {
                lastAccessDenied = error
                if (attempt >= MOVE_MAX_ATTEMPTS) {
                    throw error
                }
                runCatching { Thread.sleep(delayMs) }
                delayMs *= 2L
            }
        }
        throw lastAccessDenied ?: IOException("Failed to move $source to $target")
    }
}

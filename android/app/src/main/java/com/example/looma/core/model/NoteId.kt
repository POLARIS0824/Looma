package com.example.looma.core.model

@JvmInline
value class NotePath(val relativePath: String)

@JvmInline
value class FolderPath(val relativePath: String) {
    companion object {
        val Root = FolderPath("")
    }
}

data class NoteId(
    val vaultId: VaultId,
    val path: NotePath,
)

data class VaultFolder(
    val vaultId: VaultId,
    val path: FolderPath,
) {
    val name: String get() = path.relativePath.substringAfterLast('/')
}

fun String.removeMarkdownSuffix(): String =
    if (endsWith(".md", ignoreCase = true)) dropLast(3) else this

fun NotePath.parentFolder(): FolderPath {
    val slash = relativePath.lastIndexOf('/')
    return if (slash < 0) FolderPath.Root else FolderPath(relativePath.substring(0, slash))
}

fun FolderPath.parentFolder(): FolderPath {
    val slash = relativePath.lastIndexOf('/')
    return when {
        relativePath.isEmpty() -> this
        slash < 0 -> FolderPath.Root
        else -> FolderPath(relativePath.substring(0, slash))
    }
}

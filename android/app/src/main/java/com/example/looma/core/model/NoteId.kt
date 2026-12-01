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
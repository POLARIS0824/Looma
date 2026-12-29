package com.example.looma.desktop

import com.example.looma.core.index.NoteIndex
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.note.NoteStore
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface DesktopFileOpenOutcome {
    data class OpenedExisting(val noteId: NoteId) : DesktopFileOpenOutcome
    data class Imported(val noteId: NoteId) : DesktopFileOpenOutcome
    data class SkippedExisting(val noteId: NoteId) : DesktopFileOpenOutcome
    data object Ignored : DesktopFileOpenOutcome
}

private const val VaultMarkdownSuffix = ".md"
private val CliSupportedMarkdownExtensions = setOf("md", "markdown")

internal fun isSupportedMarkdownFile(file: File): Boolean =
    file.isFile &&
        file.canRead() &&
        file.extension.lowercase(Locale.ROOT) in CliSupportedMarkdownExtensions

internal fun resolveVaultInternalNoteId(file: File, vault: Vault): NoteId? {
    val canonicalFile = runCatching { file.canonicalFile }.getOrNull() ?: return null
    if (!canonicalFile.isFile || !canonicalFile.canRead()) return null
    val canonicalRoot = runCatching { File(vault.rootPath).canonicalFile }.getOrNull() ?: return null
    val rootPath = canonicalRoot.toPath()
    val filePath = canonicalFile.toPath()
    if (!filePath.startsWith(rootPath)) return null
    val relative = canonicalFile.relativeTo(canonicalRoot).invariantSeparatorsPath
    if (relative.isBlank() || !relative.endsWith(VaultMarkdownSuffix, ignoreCase = true)) {
        return null
    }
    val segments = relative.split('/')
    if (segments.any { it.isBlank() || it.startsWith('.') }) {
        return null
    }
    return NoteId(vault.id, NotePath(relative))
}

internal fun isHiddenPathInsideVault(file: File, vault: Vault): Boolean {
    val canonicalFile = runCatching { file.canonicalFile }.getOrNull() ?: return false
    val canonicalRoot = runCatching { File(vault.rootPath).canonicalFile }.getOrNull() ?: return false
    if (!canonicalFile.toPath().startsWith(canonicalRoot.toPath())) return false
    val relative = canonicalFile.relativeTo(canonicalRoot).invariantSeparatorsPath
    return relative.isNotEmpty() && relative.split('/').any { it.startsWith('.') }
}

suspend fun openDesktopMarkdownFile(
    file: File,
    vault: Vault,
    noteStore: NoteStore,
    noteIndex: NoteIndex,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): DesktopFileOpenOutcome {
    val canonicalFile = withContext(ioDispatcher) {
        runCatching { file.canonicalFile }.getOrNull()
    } ?: return DesktopFileOpenOutcome.Ignored

    val supported = withContext(ioDispatcher) {
        isSupportedMarkdownFile(canonicalFile)
    }
    if (!supported) {
        return DesktopFileOpenOutcome.Ignored
    }

    val existingNoteId = withContext(ioDispatcher) {
        resolveVaultInternalNoteId(canonicalFile, vault)
    }
    if (existingNoteId != null) {
        val alreadyIndexed = noteIndex.listing.value
            ?.takeIf { it.vault.id == vault.id }
            ?.items
            ?.any { it.id == existingNoteId } == true
        if (!alreadyIndexed) {
            noteIndex.refresh(force = false)
        }
        return DesktopFileOpenOutcome.OpenedExisting(existingNoteId)
    }

    val hiddenInVault = withContext(ioDispatcher) {
        isHiddenPathInsideVault(canonicalFile, vault)
    }
    if (hiddenInVault) {
        return DesktopFileOpenOutcome.Ignored
    }

    val importResult = importMarkdownFilesDetailed(
        files = listOf(canonicalFile),
        noteStore = noteStore,
        ioDispatcher = ioDispatcher,
    )
    return when {
        importResult.imported.isNotEmpty() -> {
            noteIndex.refresh(force = false)
            DesktopFileOpenOutcome.Imported(importResult.imported.first())
        }
        importResult.skippedExisting.isNotEmpty() -> {
            val existingId = importResult.skippedExisting.first()
            val alreadyIndexed = noteIndex.listing.value
                ?.takeIf { it.vault.id == vault.id }
                ?.items
                ?.any { it.id == existingId } == true
            if (!alreadyIndexed) {
                noteIndex.refresh(force = false)
            }
            DesktopFileOpenOutcome.SkippedExisting(existingId)
        }
        else -> DesktopFileOpenOutcome.Ignored
    }
}

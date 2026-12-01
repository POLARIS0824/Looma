package com.example.looma.core.note

import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault

data class WrittenContent(
    val text: String,
    val fingerprint: FileFingerprint,
)

data class ChangedNote(
    val path: NotePath,
    val written: WrittenContent? = null,
)

data class NoteChange(
    val vault: Vault,
    val changed: List<ChangedNote> = emptyList(),
    val removed: List<NotePath> = emptyList(),
)

interface NoteIndexPort {
    suspend fun apply(change: NoteChange)
}

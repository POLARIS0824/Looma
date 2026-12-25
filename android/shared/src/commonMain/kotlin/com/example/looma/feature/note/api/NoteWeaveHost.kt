package com.example.looma.feature.note.api

import com.example.looma.core.model.NoteId

data class NoteInsertion(
    val at: Int,
    val text: String,
)

data class NoteSnapshot(
    val content: String,
    val draftVersion: Long,
    val epoch: Long = 0L,
    val noteId: NoteId? = null,
)

enum class WeaveResult { Applied, Stale, NotReady, SaveFailed }

interface NoteWeaveHost {
    val currentNoteId: NoteId
    fun snapshot(): NoteSnapshot
    suspend fun commit(base: NoteSnapshot, insertion: NoteInsertion): WeaveResult
}

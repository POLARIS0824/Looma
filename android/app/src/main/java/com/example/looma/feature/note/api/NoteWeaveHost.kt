package com.example.looma.feature.note.api

import com.example.looma.core.model.NoteId

// 定义外部功能（Weave）向当前笔记安全插入内容的契约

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

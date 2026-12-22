package com.example.looma.feature.note.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.note.Note
import com.example.looma.feature.note.ui.editor.NoteBuffer
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 封装单篇笔记的内存草稿、磁盘基线（baseline / revision）、
 * 脏状态判断（isDirty）、变更事件通知（mutations）以及重命名后的草稿 rebase
 */
internal class NoteDraft {
    private val _mutations = MutableSharedFlow<Long>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val mutations: SharedFlow<Long> = _mutations.asSharedFlow()

    var buffer by mutableStateOf(createBuffer("", TextRange.Zero))
        private set
    private var baseline by mutableStateOf("")
    private var baselineVersion by mutableLongStateOf(0L)
    var revision: NoteRevision = NoteRevision.Unknown
        private set

    val content: String get() = buffer.snapshot()
    val version: Long get() = buffer.version
    val isDirty: Boolean
        get() {
            if (buffer.version == baselineVersion) return false
            if (buffer.length != baseline.length) return true
            return buffer.snapshot() != baseline
        }

    fun replaceFromDisk(note: Note, selection: TextRange = TextRange.Zero) {
        replaceFromDisk(note.content, note.revision, selection)
    }

    fun replaceFromDisk(content: String, revision: NoteRevision, selection: TextRange = TextRange.Zero) {
        buffer.onVersionChanged = null
        buffer.binding = null
        buffer = createBuffer(content, selection)
        markWritten(content, revision)
    }

    private fun createBuffer(content: String, selection: TextRange): NoteBuffer =
        NoteBuffer(content, selection).apply {
            onVersionChanged = { version -> _mutations.tryEmit(version) }
        }

    fun markWritten(content: String, revision: NoteRevision) {
        baseline = content
        this.revision = revision
        baselineVersion = if (buffer.length == content.length && buffer.snapshot() == content) {
            buffer.version
        } else {
            -1L
        }
    }

    fun rebaseAfterRename(note: Note): NoteSaveProblem.Conflict? {
        val rewritten = note.content != baseline
        val hadLocalEdits = isDirty
        if (!hadLocalEdits && rewritten) {
            val caret = buffer.selection
            val clamped = TextRange(
                caret.start.coerceAtMost(note.content.length),
                caret.end.coerceAtMost(note.content.length),
            )
            buffer.replaceRange(0, buffer.length, note.content, clamped)
        }
        markWritten(note.content, note.revision)
        return if (rewritten && isDirty) NoteSaveProblem.Conflict(note.revision) else null
    }
}

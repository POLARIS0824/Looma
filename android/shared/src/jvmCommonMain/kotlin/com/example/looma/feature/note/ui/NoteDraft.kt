package com.example.looma.feature.note.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.note.LineEnding
import com.example.looma.core.note.Note
import com.example.looma.core.note.normalizeLineEndings
import com.example.looma.feature.note.ui.editor.NoteBuffer
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class NoteDraft {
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
    var lineEnding: LineEnding = LineEnding.LF
        private set

    val content: String get() = buffer.snapshot()
    val version: Long get() = buffer.version
    val isDirty: Boolean
        get() {
            if (buffer.version == baselineVersion) return false
            if (buffer.length != baseline.length) return true
            return !matchesBaseline(baseline)
        }

    fun replaceFromDisk(note: Note, selection: TextRange = TextRange.Zero) {
        replaceFromDisk(note.content, note.revision, selection, note.lineEnding)
    }

    fun replaceFromDisk(
        content: String,
        revision: NoteRevision,
        selection: TextRange = TextRange.Zero,
        lineEnding: LineEnding = LineEnding.LF,
    ) {
        val normalized = normalizeLineEndings(content)
        buffer.onVersionChanged = null
        buffer.binding = null
        buffer = createBuffer(normalized, selection)
        markWritten(normalized, revision, lineEnding)
    }

    private fun createBuffer(content: String, selection: TextRange): NoteBuffer =
        NoteBuffer(content, selection).apply {
            onVersionChanged = { version -> _mutations.tryEmit(version) }
        }

    fun markWritten(
        content: String,
        revision: NoteRevision,
        lineEnding: LineEnding = this.lineEnding,
    ) {
        val normalized = normalizeLineEndings(content)
        baseline = normalized
        this.revision = revision
        this.lineEnding = lineEnding
        baselineVersion = if (matchesBaseline(normalized)) {
            buffer.version
        } else {
            -1L
        }
    }

    private fun matchesBaseline(target: String): Boolean {
        val len = target.length
        if (buffer.length != len) return false
        var offset = 0
        while (offset < len) {
            val end = (offset + BASELINE_COMPARE_CHUNK_CHARS).coerceAtMost(len)
            if (!target.regionMatches(offset, buffer.substring(offset, end), 0, end - offset)) {
                return false
            }
            offset = end
        }
        return true
    }

    fun rebaseAfterRename(note: Note): NoteSaveProblem.Conflict? {
        val normalized = normalizeLineEndings(note.content)
        val rewritten = normalized != baseline
        val hadLocalEdits = isDirty
        if (!hadLocalEdits && rewritten) {
            val caret = buffer.selection
            val clamped = TextRange(
                caret.start.coerceAtMost(normalized.length),
                caret.end.coerceAtMost(normalized.length),
            )
            buffer.replaceRange(0, buffer.length, normalized, clamped, isolateUndo = true)
        }
        markWritten(normalized, note.revision, note.lineEnding)
        return if (rewritten && isDirty) NoteSaveProblem.Conflict(note.revision) else null
    }

    companion object {
        private const val BASELINE_COMPARE_CHUNK_CHARS = 4 * 1024
    }
}

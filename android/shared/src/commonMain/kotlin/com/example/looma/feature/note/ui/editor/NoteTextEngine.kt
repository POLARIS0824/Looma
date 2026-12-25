package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange

interface NoteTextEngine {
    val length: Int
    val canUndo: Boolean
    val canRedo: Boolean
    fun snapshot(): String
    fun replace(start: Int, end: Int, replacement: String, isolateUndo: Boolean = false)
    fun undo(): Boolean
    fun redo(): Boolean
    fun readSelection(): TextRange
    fun applySelection(range: TextRange)
    fun setOnMutated(listener: (() -> Unit)?)
}

expect fun createNoteTextEngine(initialText: String): NoteTextEngine

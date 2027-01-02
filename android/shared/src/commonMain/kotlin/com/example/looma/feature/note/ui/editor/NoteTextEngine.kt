package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.text.TextRange

data class TextEditDelta(
    val start: Int,
    val deletedLength: Int,
    val insertedText: String,
)

interface NoteTextEngine {
    val length: Int
    val canUndo: Boolean
    val canRedo: Boolean
    fun snapshot(): String
    fun substring(start: Int, end: Int): String
    fun charAt(index: Int): Char
    fun replace(start: Int, end: Int, replacement: String, isolateUndo: Boolean = false)
    fun undo(): Boolean
    fun redo(): Boolean
    fun readSelection(): TextRange
    fun applySelection(range: TextRange)
    fun setOnMutated(listener: ((TextEditDelta?) -> Unit)?)
}

expect fun createNoteTextEngine(initialText: String): NoteTextEngine

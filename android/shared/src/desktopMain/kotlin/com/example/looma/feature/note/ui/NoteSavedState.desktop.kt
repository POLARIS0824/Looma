package com.example.looma.feature.note.ui

import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle

private const val EDITOR_SELECTION_START = "note-editor-selection-start"
private const val EDITOR_SELECTION_END = "note-editor-selection-end"

internal actual fun readSavedEditorSelection(savedStateHandle: SavedStateHandle): TextRange? {
    val start = savedStateHandle.get<Int>(EDITOR_SELECTION_START) ?: return null
    val end = savedStateHandle.get<Int>(EDITOR_SELECTION_END) ?: return null
    return TextRange(start, end)
}

internal actual fun registerEditorSelectionSaver(
    savedStateHandle: SavedStateHandle,
    currentSelection: () -> TextRange,
) {
    val selection = currentSelection()
    savedStateHandle[EDITOR_SELECTION_START] = selection.start
    savedStateHandle[EDITOR_SELECTION_END] = selection.end
}

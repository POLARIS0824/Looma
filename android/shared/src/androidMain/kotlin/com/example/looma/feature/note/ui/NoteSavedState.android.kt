package com.example.looma.feature.note.ui

import android.os.Bundle
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle

private const val EDITOR_SELECTION = "note-editor-selection"

internal actual fun readSavedEditorSelection(savedStateHandle: SavedStateHandle): TextRange? =
    savedStateHandle.get<Bundle>(EDITOR_SELECTION)
        ?.getIntArray(EDITOR_SELECTION)
        ?.takeIf { it.size == 2 }
        ?.let { TextRange(it[0], it[1]) }

internal actual fun registerEditorSelectionSaver(
    savedStateHandle: SavedStateHandle,
    currentSelection: () -> TextRange,
) {
    savedStateHandle.setSavedStateProvider(EDITOR_SELECTION) {
        val selection = currentSelection()
        Bundle().apply {
            putIntArray(EDITOR_SELECTION, intArrayOf(selection.start, selection.end))
        }
    }
}

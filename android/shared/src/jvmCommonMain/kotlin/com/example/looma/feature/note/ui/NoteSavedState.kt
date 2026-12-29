package com.example.looma.feature.note.ui

import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle

internal expect fun readSavedEditorSelection(savedStateHandle: SavedStateHandle): TextRange?

internal expect fun registerEditorSelectionSaver(
    savedStateHandle: SavedStateHandle,
    currentSelection: () -> TextRange,
)

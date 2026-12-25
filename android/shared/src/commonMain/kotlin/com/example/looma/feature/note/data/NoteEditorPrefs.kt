package com.example.looma.feature.note.data

import com.example.looma.feature.note.domain.ToolbarItem

data class NoteEditorPrefs(
    val showInlineTitle: Boolean = true,
    val keepEmptyNotes: Boolean = false,
    val toolbarOrder: List<ToolbarItem> = ToolbarItem.DEFAULT_ORDER,
)

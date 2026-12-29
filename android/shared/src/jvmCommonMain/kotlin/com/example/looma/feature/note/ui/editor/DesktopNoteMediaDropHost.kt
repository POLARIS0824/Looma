package com.example.looma.feature.note.ui.editor

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class DesktopNoteMediaDropHost {
    private var handler by mutableStateOf<((List<EditorMediaPasteItem>) -> Unit)?>(null)

    val hasActiveEditor: Boolean
        get() = handler != null

    fun register(onDropMedia: (List<EditorMediaPasteItem>) -> Unit) {
        handler = onDropMedia
    }

    fun unregister(onDropMedia: (List<EditorMediaPasteItem>) -> Unit) {
        if (handler === onDropMedia) {
            handler = null
        }
    }

    fun dispatch(items: List<EditorMediaPasteItem>): Boolean {
        val current = handler ?: return false
        current(items)
        return true
    }
}

val LocalDesktopNoteMediaDropHost = compositionLocalOf<DesktopNoteMediaDropHost?> { null }

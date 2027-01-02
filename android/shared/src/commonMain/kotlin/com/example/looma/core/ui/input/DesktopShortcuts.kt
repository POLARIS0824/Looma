package com.example.looma.core.ui.input

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

enum class DesktopShortcut {
    NewNote,
    Search,
    Save,
    ToggleEditMode,
    ZoomIn,
    ZoomOut,
    ZoomReset,
    NavigateBack,
    Refresh,
    SelectAll,
    OpenVault,
    ToggleLayout,
    Quit,
}

fun interface DesktopShortcutHandler {
    fun handle(shortcut: DesktopShortcut): Boolean
}

class DesktopShortcutRegistry {
    private val handlers = mutableListOf<DesktopShortcutHandler>()

    fun register(handler: DesktopShortcutHandler) {
        handlers.removeAll { it === handler }
        handlers.add(handler)
    }

    fun unregister(handler: DesktopShortcutHandler) {
        handlers.removeAll { it === handler }
    }

    fun dispatch(shortcut: DesktopShortcut): Boolean {
        val snapshot = handlers.asReversed().toList()
        for (handler in snapshot) {
            if (handler.handle(shortcut)) return true
        }
        return false
    }
}

val LocalDesktopShortcutRegistry = compositionLocalOf<DesktopShortcutRegistry?> { null }

fun matchDesktopShortcut(
    key: Key,
    isCtrlPressed: Boolean = false,
    isMetaPressed: Boolean = false,
    isAltPressed: Boolean = false,
    isShiftPressed: Boolean = false,
): DesktopShortcut? {
    val primary = isCtrlPressed || isMetaPressed
    return when {
        key == Key.Escape && !primary && !isAltPressed && !isShiftPressed -> DesktopShortcut.NavigateBack
        key == Key.DirectionLeft && isAltPressed && !primary && !isShiftPressed -> DesktopShortcut.NavigateBack
        key == Key.F5 && !primary && !isAltPressed -> DesktopShortcut.Refresh
        primary && !isAltPressed -> when {
            key == Key.N && !isShiftPressed -> DesktopShortcut.NewNote
            (key == Key.K || key == Key.F) && !isShiftPressed -> DesktopShortcut.Search
            key == Key.S && !isShiftPressed -> DesktopShortcut.Save
            key == Key.E && !isShiftPressed -> DesktopShortcut.ToggleEditMode
            key == Key.Equals || key == Key.Plus || key == Key.NumPadAdd -> DesktopShortcut.ZoomIn
            key == Key.Minus || key == Key.NumPadSubtract -> DesktopShortcut.ZoomOut
            (key == Key.Zero || key == Key.NumPad0) && !isShiftPressed -> DesktopShortcut.ZoomReset
            key == Key.R && !isShiftPressed -> DesktopShortcut.Refresh
            key == Key.A && !isShiftPressed -> DesktopShortcut.SelectAll
            key == Key.O && !isShiftPressed -> DesktopShortcut.OpenVault
            key == Key.L && isShiftPressed -> DesktopShortcut.ToggleLayout
            key == Key.Q && !isShiftPressed -> DesktopShortcut.Quit
            else -> null
        }
        else -> null
    }
}

fun KeyEvent.matchDesktopShortcut(): DesktopShortcut? {
    if (type != KeyEventType.KeyDown) return null
    return matchDesktopShortcut(
        key = key,
        isCtrlPressed = isCtrlPressed,
        isMetaPressed = isMetaPressed,
        isAltPressed = isAltPressed,
        isShiftPressed = isShiftPressed,
    )
}

fun Modifier.desktopShortcuts(
    enabled: Boolean = true,
    onShortcut: (DesktopShortcut) -> Boolean,
): Modifier = if (!enabled) {
    this
} else {
    onKeyEvent { event ->
        val shortcut = event.matchDesktopShortcut() ?: return@onKeyEvent false
        onShortcut(shortcut)
    }
}

package com.example.looma.core.ui.input

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopShortcutsTest {

    @Test
    fun matchesBackNavigationShortcuts() {
        assertEquals(DesktopShortcut.NavigateBack, matchDesktopShortcut(Key.Escape))
        assertEquals(
            DesktopShortcut.NavigateBack,
            matchDesktopShortcut(Key.DirectionLeft, isAltPressed = true),
        )
        assertNull(matchDesktopShortcut(Key.DirectionLeft))
        assertNull(matchDesktopShortcut(Key.Escape, isCtrlPressed = true))
    }

    @Test
    fun matchesZoomShortcuts() {
        assertEquals(DesktopShortcut.ZoomIn, matchDesktopShortcut(Key.Equals, isCtrlPressed = true))
        assertEquals(DesktopShortcut.ZoomIn, matchDesktopShortcut(Key.Plus, isCtrlPressed = true))
        assertEquals(DesktopShortcut.ZoomIn, matchDesktopShortcut(Key.NumPadAdd, isMetaPressed = true))
        assertEquals(DesktopShortcut.ZoomOut, matchDesktopShortcut(Key.Minus, isCtrlPressed = true))
        assertEquals(DesktopShortcut.ZoomOut, matchDesktopShortcut(Key.NumPadSubtract, isCtrlPressed = true))
        assertEquals(DesktopShortcut.ZoomReset, matchDesktopShortcut(Key.Zero, isCtrlPressed = true))
        assertEquals(DesktopShortcut.ZoomReset, matchDesktopShortcut(Key.NumPad0, isCtrlPressed = true))
    }

    @Test
    fun matchesEditingAndAppShortcuts() {
        assertEquals(DesktopShortcut.NewNote, matchDesktopShortcut(Key.N, isCtrlPressed = true))
        assertEquals(DesktopShortcut.Search, matchDesktopShortcut(Key.K, isCtrlPressed = true))
        assertEquals(DesktopShortcut.Search, matchDesktopShortcut(Key.F, isCtrlPressed = true))
        assertEquals(DesktopShortcut.Save, matchDesktopShortcut(Key.S, isCtrlPressed = true))
        assertEquals(DesktopShortcut.ToggleEditMode, matchDesktopShortcut(Key.E, isCtrlPressed = true))
        assertEquals(DesktopShortcut.SelectAll, matchDesktopShortcut(Key.A, isCtrlPressed = true))
        assertEquals(DesktopShortcut.OpenVault, matchDesktopShortcut(Key.O, isCtrlPressed = true))
        assertEquals(DesktopShortcut.Refresh, matchDesktopShortcut(Key.F5))
        assertEquals(DesktopShortcut.Refresh, matchDesktopShortcut(Key.R, isCtrlPressed = true))
        assertEquals(
            DesktopShortcut.ToggleLayout,
            matchDesktopShortcut(Key.L, isCtrlPressed = true, isShiftPressed = true),
        )
        assertEquals(DesktopShortcut.Quit, matchDesktopShortcut(Key.Q, isCtrlPressed = true))
        assertNull(matchDesktopShortcut(Key.N))
    }
}

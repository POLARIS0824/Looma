package com.example.looma.core.ui.input

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun registryDispatchesMostRecentlyRegisteredFirstWithFallthrough() {
        val registry = DesktopShortcutRegistry()
        assertFalse(registry.dispatch(DesktopShortcut.Save))

        val calls = mutableListOf<String>()
        val bottom = DesktopShortcutHandler { shortcut ->
            calls += "bottom:$shortcut"
            shortcut == DesktopShortcut.Search
        }
        val top = DesktopShortcutHandler { shortcut ->
            calls += "top:$shortcut"
            shortcut == DesktopShortcut.Save
        }

        registry.register(bottom)
        registry.register(top)

        assertTrue(registry.dispatch(DesktopShortcut.Save))
        assertEquals(listOf("top:Save"), calls)

        calls.clear()
        assertTrue(registry.dispatch(DesktopShortcut.Search))
        assertEquals(listOf("top:Search", "bottom:Search"), calls)

        calls.clear()
        assertFalse(registry.dispatch(DesktopShortcut.ToggleLayout))
        assertEquals(listOf("top:ToggleLayout", "bottom:ToggleLayout"), calls)
    }

    @Test
    fun registryUnregisterAndReregisterMaintainCleanStack() {
        val registry = DesktopShortcutRegistry()
        val calls = mutableListOf<String>()
        val first = DesktopShortcutHandler {
            calls += "first"
            true
        }
        val second = DesktopShortcutHandler {
            calls += "second"
            true
        }

        registry.register(first)
        registry.register(second)
        registry.register(first)

        assertTrue(registry.dispatch(DesktopShortcut.Save))
        assertEquals(listOf("first"), calls)

        calls.clear()
        registry.unregister(first)
        assertTrue(registry.dispatch(DesktopShortcut.Save))
        assertEquals(listOf("second"), calls)

        calls.clear()
        registry.unregister(second)
        assertFalse(registry.dispatch(DesktopShortcut.Save))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun registryAllowsUnregisterDuringDispatchWithoutConcurrentModification() {
        val registry = DesktopShortcutRegistry()
        val calls = mutableListOf<String>()
        lateinit var selfRemoving: DesktopShortcutHandler
        selfRemoving = DesktopShortcutHandler {
            calls += "selfRemoving"
            registry.unregister(selfRemoving)
            false
        }
        val fallback = DesktopShortcutHandler {
            calls += "fallback"
            true
        }

        registry.register(fallback)
        registry.register(selfRemoving)

        assertTrue(registry.dispatch(DesktopShortcut.NavigateBack))
        assertEquals(listOf("selfRemoving", "fallback"), calls)

        calls.clear()
        assertTrue(registry.dispatch(DesktopShortcut.NavigateBack))
        assertEquals(listOf("fallback"), calls)
    }
}

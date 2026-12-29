package com.example.looma.core.platform

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Win32WindowChromeTest {

    @Test
    fun appliesModernImmersiveDarkModeAttributeWithoutFallbackWhenSucceeded() {
        val calls = mutableListOf<Pair<Int, Int>>()
        val applied = applyDwmDarkTitleBarAttribute(darkMode = true) { attr, value ->
            calls.add(attr to value)
            0
        }

        assertTrue(applied)
        assertEquals(listOf(DWMWA_USE_IMMERSIVE_DARK_MODE to 1), calls)
    }

    @Test
    fun fallsBackToLegacyAttributeWhenModernAttributeReturnsErrorHResult() {
        val calls = mutableListOf<Pair<Int, Int>>()
        val applied = applyDwmDarkTitleBarAttribute(darkMode = false) { attr, value ->
            calls.add(attr to value)
            if (attr == DWMWA_USE_IMMERSIVE_DARK_MODE) -2147024809 else 0
        }

        assertTrue(applied)
        assertEquals(
            listOf(
                DWMWA_USE_IMMERSIVE_DARK_MODE to 0,
                DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1 to 0,
            ),
            calls,
        )
    }

    @Test
    fun returnsFalseWhenBothAttributesFailOrThrow() {
        val failed = applyDwmDarkTitleBarAttribute(darkMode = true) { _, _ -> -1 }
        assertFalse(failed)

        val threw = applyDwmDarkTitleBarAttribute(darkMode = true) { _, _ ->
            throw UnsatisfiedLinkError("dwmapi unavailable")
        }
        assertFalse(threw)
    }

    @Test
    fun skipsNativeCallsWhenNonWindowsHeadlessOrWindowMissing() {
        var resolved = false
        var called = false

        val nonWindows = applyWindowsDarkTitleBar(
            window = null,
            darkMode = true,
            isWindows = false,
            isHeadless = false,
            resolveHwnd = {
                resolved = true
                WinDef.HWND(Pointer.createConstant(1L))
            },
            setAttribute = { _, _, _ ->
                called = true
                0
            },
        )
        assertFalse(nonWindows)
        assertFalse(resolved)
        assertFalse(called)

        val headless = applyWindowsDarkTitleBar(
            window = null,
            darkMode = true,
            isWindows = true,
            isHeadless = true,
            resolveHwnd = {
                resolved = true
                WinDef.HWND(Pointer.createConstant(1L))
            },
            setAttribute = { _, _, _ ->
                called = true
                0
            },
        )
        assertFalse(headless)
        assertFalse(resolved)
        assertFalse(called)

        val nullWindow = applyWindowsDarkTitleBar(
            window = null,
            darkMode = true,
            isWindows = true,
            isHeadless = false,
            resolveHwnd = {
                resolved = true
                WinDef.HWND(Pointer.createConstant(1L))
            },
            setAttribute = { _, _, _ ->
                called = true
                0
            },
        )
        assertFalse(nullWindow)
        assertFalse(resolved)
        assertFalse(called)
    }
}

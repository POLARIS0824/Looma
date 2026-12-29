package com.example.looma.core.platform

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.GraphicsEnvironment
import java.awt.Window

internal const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
internal const val DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1 = 19

internal interface WinDwmapi : StdCallLibrary {
    fun DwmSetWindowAttribute(
        hwnd: WinDef.HWND,
        dwAttribute: Int,
        pvAttribute: IntByReference,
        cbAttribute: Int,
    ): Int

    companion object {
        val INSTANCE: WinDwmapi by lazy {
            Native.load("dwmapi", WinDwmapi::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }
}

internal fun applyDwmDarkTitleBarAttribute(
    darkMode: Boolean,
    setAttribute: (attribute: Int, value: Int) -> Int,
): Boolean {
    val flag = if (darkMode) 1 else 0
    val primaryHr = runCatching {
        setAttribute(DWMWA_USE_IMMERSIVE_DARK_MODE, flag)
    }.getOrElse { return false }
    if (primaryHr >= 0) return true
    val fallbackHr = runCatching {
        setAttribute(DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1, flag)
    }.getOrElse { return false }
    return fallbackHr >= 0
}

private fun resolveWindowHwnd(window: Window): WinDef.HWND? = runCatching {
    if (!window.isDisplayable) return@runCatching null
    val pointer = Native.getComponentPointer(window)
    if (pointer == null || pointer == Pointer.NULL) null else WinDef.HWND(pointer)
}.getOrNull()

internal fun applyWindowsDarkTitleBar(
    window: Window?,
    darkMode: Boolean,
    isWindows: Boolean,
    isHeadless: Boolean,
    resolveHwnd: (Window) -> WinDef.HWND?,
    setAttribute: (WinDef.HWND, Int, Int) -> Int,
): Boolean {
    if (!isWindows || isHeadless || window == null) return false
    val hwnd = runCatching { resolveHwnd(window) }.getOrNull() ?: return false
    return applyDwmDarkTitleBarAttribute(darkMode = darkMode) { attribute, value ->
        setAttribute(hwnd, attribute, value)
    }
}

fun applyWindowsDarkTitleBar(
    window: Window,
    darkMode: Boolean,
): Boolean = applyWindowsDarkTitleBar(
    window = window,
    darkMode = darkMode,
    isWindows = isWindowsOs(),
    isHeadless = GraphicsEnvironment.isHeadless(),
    resolveHwnd = ::resolveWindowHwnd,
    setAttribute = { hwnd, attribute, value ->
        WinDwmapi.INSTANCE.DwmSetWindowAttribute(
            hwnd,
            attribute,
            IntByReference(value),
            Integer.BYTES,
        )
    },
)

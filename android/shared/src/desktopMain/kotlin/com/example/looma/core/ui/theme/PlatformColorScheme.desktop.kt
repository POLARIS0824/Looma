package com.example.looma.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import java.awt.GraphicsEnvironment
import java.awt.Toolkit

@Composable
actual fun platformColorScheme(
    darkTheme: Boolean,
    dynamicColor: Boolean,
    preset: ThemePreset,
): ColorScheme = remember(darkTheme, dynamicColor, preset) {
    val accent = if (dynamicColor) readWindowsAccentColor() else null
    desktopColorScheme(
        darkTheme = darkTheme,
        dynamicColor = dynamicColor,
        preset = preset,
        windowsAccent = accent,
    )
}

internal fun desktopColorScheme(
    darkTheme: Boolean,
    dynamicColor: Boolean,
    preset: ThemePreset,
    windowsAccent: Color?,
): ColorScheme {
    val base = presetScheme(preset, darkTheme)
    if (!dynamicColor || windowsAccent == null) return base
    val primary = if (darkTheme) {
        lerp(windowsAccent, Color.White, 0.35f)
    } else {
        lerp(windowsAccent, Color.Black, 0.15f)
    }
    val onPrimary = if (primary.luminance() > 0.45f) Color(0xFF1B1B21) else Color.White
    val primaryContainer = if (darkTheme) {
        lerp(windowsAccent, base.surface, 0.55f)
    } else {
        lerp(windowsAccent, Color.White, 0.78f)
    }
    val onPrimaryContainer = if (primaryContainer.luminance() > 0.45f) {
        lerp(windowsAccent, Color.Black, 0.55f)
    } else {
        lerp(windowsAccent, Color.White, 0.85f)
    }
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        surfaceTint = primary,
    )
}

private val cachedWindowsAccent: Color? by lazy {
    val osName = System.getProperty("os.name").orEmpty()
    if (!osName.startsWith("Windows", ignoreCase = true)) return@lazy null
    if (GraphicsEnvironment.isHeadless()) return@lazy null
    runCatching {
        val raw = Toolkit.getDefaultToolkit().getDesktopProperty("win.dwm.colorizationColor")
        when (raw) {
            is java.awt.Color -> Color(raw.red, raw.green, raw.blue)
            is Number -> Color(raw.toInt() or 0xFF000000.toInt())
            else -> null
        }
    }.getOrNull()
}

private fun readWindowsAccentColor(): Color? = cachedWindowsAccent

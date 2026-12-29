package com.example.looma.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.example.looma.core.platform.isWindowsOs
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.beans.PropertyChangeListener

internal const val WindowsAccentDesktopProperty = "win.dwm.colorizationColor"

@Composable
actual fun platformColorScheme(
    darkTheme: Boolean,
    dynamicColor: Boolean,
    preset: ThemePreset,
): ColorScheme {
    var windowsAccent by remember(dynamicColor) {
        mutableStateOf(if (dynamicColor) readWindowsAccentColor() else null)
    }
    DisposableEffect(dynamicColor) {
        if (!dynamicColor) {
            windowsAccent = null
            return@DisposableEffect onDispose {}
        }
        val dispose = subscribeWindowsAccentColor(
            isWindows = isWindowsOs(),
            isHeadless = GraphicsEnvironment.isHeadless(),
            readProperty = { Toolkit.getDefaultToolkit().getDesktopProperty(WindowsAccentDesktopProperty) },
            addListener = { name, listener ->
                Toolkit.getDefaultToolkit().addPropertyChangeListener(name, listener)
            },
            removeListener = { name, listener ->
                Toolkit.getDefaultToolkit().removePropertyChangeListener(name, listener)
            },
            onAccentChanged = { windowsAccent = it },
        )
        onDispose { dispose() }
    }
    return remember(darkTheme, dynamicColor, preset, windowsAccent) {
        desktopColorScheme(
            darkTheme = darkTheme,
            dynamicColor = dynamicColor,
            preset = preset,
            windowsAccent = windowsAccent,
        )
    }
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

internal fun parseWindowsAccentColor(raw: Any?): Color? = when (raw) {
    is java.awt.Color -> Color(raw.red, raw.green, raw.blue)
    is Number -> Color(raw.toInt() or 0xFF000000.toInt())
    else -> null
}

internal fun subscribeWindowsAccentColor(
    isWindows: Boolean,
    isHeadless: Boolean,
    readProperty: () -> Any?,
    addListener: (String, PropertyChangeListener) -> Unit,
    removeListener: (String, PropertyChangeListener) -> Unit,
    onAccentChanged: (Color?) -> Unit,
): () -> Unit {
    if (!isWindows || isHeadless) {
        onAccentChanged(null)
        return {}
    }
    onAccentChanged(runCatching { parseWindowsAccentColor(readProperty()) }.getOrNull())
    val listener = PropertyChangeListener { event ->
        val updated = parseWindowsAccentColor(event.newValue)
            ?: runCatching { parseWindowsAccentColor(readProperty()) }.getOrNull()
        onAccentChanged(updated)
    }
    val registered = runCatching {
        addListener(WindowsAccentDesktopProperty, listener)
        true
    }.getOrDefault(false)
    return {
        if (registered) {
            runCatching {
                removeListener(WindowsAccentDesktopProperty, listener)
            }
        }
    }
}

private fun readWindowsAccentColor(): Color? {
    if (!isWindowsOs() || GraphicsEnvironment.isHeadless()) return null
    return runCatching {
        parseWindowsAccentColor(
            Toolkit.getDefaultToolkit().getDesktopProperty(WindowsAccentDesktopProperty),
        )
    }.getOrNull()
}

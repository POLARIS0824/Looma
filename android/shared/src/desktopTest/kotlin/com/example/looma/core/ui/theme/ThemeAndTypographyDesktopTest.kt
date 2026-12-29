package com.example.looma.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import java.beans.PropertyChangeSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAndTypographyDesktopTest {

    @Test
    fun presetSchemesDifferBetweenLightAndDarkModes() {
        for (preset in ThemePreset.entries) {
            val light = presetScheme(preset, dark = false)
            val dark = presetScheme(preset, dark = true)
            assertNotEquals(light.surface, dark.surface)
            assertNotEquals(light.primary, dark.primary)
        }
    }

    @Test
    fun desktopColorSchemeFallsBackToPresetWhenDynamicDisabledOrAccentMissing() {
        for (preset in ThemePreset.entries) {
            assertEquals(
                presetScheme(preset, dark = false),
                desktopColorScheme(darkTheme = false, dynamicColor = false, preset = preset, windowsAccent = Color(0xFF0078D4)),
            )
            assertEquals(
                presetScheme(preset, dark = true),
                desktopColorScheme(darkTheme = true, dynamicColor = true, preset = preset, windowsAccent = null),
            )
        }
    }

    @Test
    fun desktopColorSchemeAppliesWindowsAccentWhenDynamicEnabled() {
        val accent = Color(0xFF0078D4)
        val baseLight = presetScheme(ThemePreset.Default, dark = false)
        val tintedLight = desktopColorScheme(
            darkTheme = false,
            dynamicColor = true,
            preset = ThemePreset.Default,
            windowsAccent = accent,
        )
        assertNotEquals(baseLight.primary, tintedLight.primary)
        assertEquals(tintedLight.primary, tintedLight.surfaceTint)
        assertNotEquals(baseLight.primaryContainer, tintedLight.primaryContainer)

        val baseDark = presetScheme(ThemePreset.Default, dark = true)
        val tintedDark = desktopColorScheme(
            darkTheme = true,
            dynamicColor = true,
            preset = ThemePreset.Default,
            windowsAccent = accent,
        )
        assertNotEquals(baseDark.primary, tintedDark.primary)
        assertEquals(tintedDark.primary, tintedDark.surfaceTint)
    }

    @Test
    fun variationSettingsEncodeHeadingAndItalicAxes() {
        val heading = loomaVariationSettings(axisWeight = 700, heading = true, fontSize = 24.sp, italic = false)
        val bodyItalic = loomaVariationSettings(axisWeight = 400, heading = false, fontSize = 14.sp, italic = true)

        assertTrue(heading.settings.any { it.axisName == "wght" })
        assertTrue(heading.settings.any { it.axisName == "wdth" })
        assertTrue(heading.settings.any { it.axisName == "opsz" })
        assertTrue(heading.settings.any { it.axisName == "ROND" })
        assertTrue(heading.settings.any { it.axisName == "slnt" })
        assertNotEquals(heading, bodyItalic)
    }

    @Test
    fun parsesWindowsAccentColorFromAwtColorAndNumber() {
        assertEquals(
            Color(0x12, 0x34, 0x56),
            parseWindowsAccentColor(java.awt.Color(0x12, 0x34, 0x56)),
        )
        assertEquals(
            Color(0xFF0078D4),
            parseWindowsAccentColor(0x000078D4),
        )
        assertNull(parseWindowsAccentColor(null))
        assertNull(parseWindowsAccentColor("not-a-color"))
    }

    @Test
    fun subscribesToWindowsAccentChangesAndCleansUpOnDispose() {
        val support = PropertyChangeSupport(this)
        var currentProperty: Any? = java.awt.Color(0x00, 0x78, 0xD4)
        val received = mutableListOf<Color?>()

        val dispose = subscribeWindowsAccentColor(
            isWindows = true,
            isHeadless = false,
            readProperty = { currentProperty },
            addListener = support::addPropertyChangeListener,
            removeListener = support::removePropertyChangeListener,
            onAccentChanged = { received.add(it) },
        )

        assertEquals(listOf(Color(0x00, 0x78, 0xD4)), received)

        val updatedAwt = java.awt.Color(0xD1, 0x34, 0x38)
        currentProperty = updatedAwt
        support.firePropertyChange(WindowsAccentDesktopProperty, null, updatedAwt)
        assertEquals(
            listOf(Color(0x00, 0x78, 0xD4), Color(0xD1, 0x34, 0x38)),
            received,
        )

        currentProperty = 0x00107C10
        support.firePropertyChange(WindowsAccentDesktopProperty, updatedAwt, null)
        assertEquals(
            listOf(Color(0x00, 0x78, 0xD4), Color(0xD1, 0x34, 0x38), Color(0xFF107C10)),
            received,
        )

        dispose()
        support.firePropertyChange(WindowsAccentDesktopProperty, null, java.awt.Color(0xFF, 0x00, 0xFF))
        assertEquals(3, received.size)
        assertFalse(support.hasListeners(WindowsAccentDesktopProperty))
    }

    @Test
    fun skipsAccentSubscriptionWhenNonWindowsOrHeadless() {
        val support = PropertyChangeSupport(this)
        val received = mutableListOf<Color?>()

        val disposeNonWindows = subscribeWindowsAccentColor(
            isWindows = false,
            isHeadless = false,
            readProperty = { java.awt.Color(0x00, 0x78, 0xD4) },
            addListener = support::addPropertyChangeListener,
            removeListener = support::removePropertyChangeListener,
            onAccentChanged = { received.add(it) },
        )
        disposeNonWindows()

        val disposeHeadless = subscribeWindowsAccentColor(
            isWindows = true,
            isHeadless = true,
            readProperty = { java.awt.Color(0x00, 0x78, 0xD4) },
            addListener = support::addPropertyChangeListener,
            removeListener = support::removePropertyChangeListener,
            onAccentChanged = { received.add(it) },
        )
        disposeHeadless()

        assertEquals(listOf(null, null), received)
        assertFalse(support.hasListeners(WindowsAccentDesktopProperty))
    }
}

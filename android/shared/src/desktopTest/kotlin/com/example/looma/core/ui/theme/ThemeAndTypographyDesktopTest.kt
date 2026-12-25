package com.example.looma.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
}

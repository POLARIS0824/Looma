package com.example.looma.core.ui.theme

import androidx.compose.material3.ColorScheme

internal fun presetScheme(preset: ThemePreset, dark: Boolean): ColorScheme =
    (if (dark) PresetDarkSchemes else PresetLightSchemes)[preset]
        ?: if (dark) LoomaDarkColors else LoomaLightColors

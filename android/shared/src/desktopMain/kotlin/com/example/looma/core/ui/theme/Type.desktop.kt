package com.example.looma.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.google_sans_flex
import org.jetbrains.compose.resources.Font as ResourceFont

@Composable
internal actual fun loomaFlexFont(
    axisWeight: Int,
    style: FontStyle,
    heading: Boolean,
    fontSize: TextUnit,
    italic: Boolean,
): Font {
    val settings = runCatching {
        loomaVariationSettings(
            axisWeight = axisWeight,
            heading = heading,
            fontSize = fontSize,
            italic = italic,
        )
    }.getOrNull()
    return if (settings != null) {
        ResourceFont(
            resource = Res.font.google_sans_flex,
            weight = FontWeight(axisWeight),
            style = style,
            variationSettings = settings,
        )
    } else {
        loomaStaticWeightFont(axisWeight = axisWeight, style = style)
    }
}

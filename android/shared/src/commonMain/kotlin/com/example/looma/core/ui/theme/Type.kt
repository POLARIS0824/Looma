package com.example.looma.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.google_sans_flex
import org.jetbrains.compose.resources.Font as ResourceFont

internal const val HEADING_WIDTH = 90f
internal const val TEXT_WIDTH = 100f
internal const val HEADING_ROUND = 80f
internal const val TEXT_ROUND = 0f

@Composable
internal expect fun loomaFlexFont(
    axisWeight: Int,
    style: FontStyle,
    heading: Boolean,
    fontSize: TextUnit,
    italic: Boolean,
): Font

internal fun loomaVariationSettings(
    axisWeight: Int,
    heading: Boolean,
    fontSize: TextUnit,
    italic: Boolean,
): FontVariation.Settings = FontVariation.Settings(
    FontVariation.weight(axisWeight),
    FontVariation.width(if (heading) HEADING_WIDTH else TEXT_WIDTH),
    FontVariation.opticalSizing(fontSize),
    FontVariation.Setting("ROND", if (heading) HEADING_ROUND else TEXT_ROUND),
    FontVariation.Setting("slnt", if (italic) -10f else 0f),
)

@Composable
internal fun loomaStaticWeightFont(
    axisWeight: Int,
    style: FontStyle,
): Font = ResourceFont(
    resource = Res.font.google_sans_flex,
    weight = FontWeight(axisWeight),
    style = style,
)

@Composable
private fun TextStyle.loomaFlex(heading: Boolean = false): TextStyle {
    val weight = fontWeight?.weight ?: 400
    val weights = listOf(weight, 400, 500, 600, 700, 750, 800).distinct()
    val fonts = buildList {
        for (axisWeight in weights) {
            add(loomaFlexFont(axisWeight, FontStyle.Normal, heading, fontSize, italic = false))
            add(loomaFlexFont(axisWeight, FontStyle.Italic, heading, fontSize, italic = true))
        }
    }
    return copy(fontFamily = FontFamily(*fonts.toTypedArray()))
}

@Composable
fun rememberLoomaTypography(): Typography {
    val base = Typography()
    return base.copy(
        displayLarge = base.displayLarge.loomaFlex(heading = true),
        displayMedium = base.displayMedium.loomaFlex(heading = true),
        displaySmall = base.displaySmall.loomaFlex(heading = true),
        headlineLarge = base.headlineLarge.loomaFlex(heading = true),
        headlineMedium = base.headlineMedium.loomaFlex(heading = true),
        headlineSmall = base.headlineSmall.loomaFlex(heading = true),
        titleLarge = base.titleLarge.loomaFlex(),
        titleMedium = base.titleMedium.loomaFlex(),
        titleSmall = base.titleSmall.loomaFlex(),
        bodyLarge = base.bodyLarge.loomaFlex(),
        bodyMedium = base.bodyMedium.loomaFlex(),
        bodySmall = base.bodySmall.loomaFlex(),
        labelLarge = base.labelLarge.loomaFlex(),
        labelMedium = base.labelMedium.loomaFlex(),
        labelSmall = base.labelSmall.loomaFlex(),
        displayLargeEmphasized = base.displayLargeEmphasized.loomaFlex(heading = true),
        displayMediumEmphasized = base.displayMediumEmphasized.loomaFlex(heading = true),
        displaySmallEmphasized = base.displaySmallEmphasized.loomaFlex(heading = true),
        headlineLargeEmphasized = base.headlineLargeEmphasized.loomaFlex(heading = true),
        headlineMediumEmphasized = base.headlineMediumEmphasized.loomaFlex(heading = true),
        headlineSmallEmphasized = base.headlineSmallEmphasized.loomaFlex(heading = true),
        titleLargeEmphasized = base.titleLargeEmphasized.loomaFlex(),
        titleMediumEmphasized = base.titleMediumEmphasized.loomaFlex(),
        titleSmallEmphasized = base.titleSmallEmphasized.loomaFlex(),
        bodyLargeEmphasized = base.bodyLargeEmphasized.loomaFlex(),
        bodyMediumEmphasized = base.bodyMediumEmphasized.loomaFlex(),
        bodySmallEmphasized = base.bodySmallEmphasized.loomaFlex(),
        labelLargeEmphasized = base.labelLargeEmphasized.loomaFlex(),
        labelMediumEmphasized = base.labelMediumEmphasized.loomaFlex(),
        labelSmallEmphasized = base.labelSmallEmphasized.loomaFlex(),
    )
}

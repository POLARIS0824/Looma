package com.example.looma.core.ui.theme

import android.graphics.Typeface
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.example.looma.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val HEADING_WIDTH = 90f
private const val TEXT_WIDTH = 100f
private const val HEADING_ROUND = 80f
private const val TEXT_ROUND = 0f

private fun TextStyle.loomaFlex(heading: Boolean = false): TextStyle {
    val weight = fontWeight?.weight ?: 400

    fun flexFont(axisWeight: Int, style: FontStyle, italic: Boolean): Font = Font(
        resId = R.font.google_sans_flex,
        weight = FontWeight(axisWeight),
        style = style,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(axisWeight),
            FontVariation.width(if (heading) HEADING_WIDTH else TEXT_WIDTH),
            FontVariation.opticalSizing(fontSize),
            FontVariation.Setting("ROND", if (heading) HEADING_ROUND else TEXT_ROUND),
            FontVariation.Setting("slnt", if (italic) -10f else 0f),
        ),
    )

    val weights = listOf(weight, 400, 500, 600, 700, 750, 800).distinct()
    val fonts = buildList {
        for (axisWeight in weights) {
            add(flexFont(axisWeight, FontStyle.Normal, italic = false))
            add(flexFont(axisWeight, FontStyle.Italic, italic = true))
        }
    }
    return copy(fontFamily = FontFamily(*fonts.toTypedArray()))
}

@Composable
fun rememberLoomaTypography(): Typography = remember {
    val base = Typography()
    base.copy(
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

@Volatile
private var cachedNoteBodyTypeface: Typeface? = null

@Composable
fun rememberNoteBodyTypeface(): Typeface {
    val cached = cachedNoteBodyTypeface
    if (cached != null) return cached
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    return produceState<Typeface>(initialValue = Typeface.SANS_SERIF, key1 = appContext) {
        val loaded = cachedNoteBodyTypeface ?: withContext(Dispatchers.IO) {
            ResourcesCompat.getFont(appContext, R.font.google_sans_flex) ?: Typeface.SANS_SERIF
        }.also { cachedNoteBodyTypeface = it }
        value = loaded
    }.value
}

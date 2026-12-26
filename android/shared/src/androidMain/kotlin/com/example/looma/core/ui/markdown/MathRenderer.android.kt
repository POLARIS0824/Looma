package com.example.looma.core.ui.markdown

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import io.ratex.DisplayList
import io.ratex.RaTeXEngine
import io.ratex.RaTeXFontLoader
import io.ratex.compose.RaTeX
import io.ratex.measure
import kotlinx.coroutines.CancellationException

actual object MathRenderer {
    actual fun activeBackend(): MathRenderBackend = MathRenderBackend.RaTeX

    actual suspend fun ensureFontsLoaded() {
        runCatching { RaTeXFontLoader.ensureLoaded() }
            .onFailure { if (it is CancellationException) throw it }
    }

    actual fun parseOrFallback(
        latex: String,
        displayMode: Boolean,
        color: Color,
    ): MathRenderContent = runCatching {
        MathRenderContent.Native(RaTeXEngine.parseBlocking(latex, displayMode, color))
    }.getOrElse {
        if (it is CancellationException) throw it
        MathRenderContent.FallbackText(latex, displayMode)
    }

    actual fun measure(
        content: MathRenderContent,
        fontSizePx: Float,
    ): MathMetrics? {
        val display = (content as? MathRenderContent.Native)?.payload as? DisplayList ?: return null
        val measured = display.measure(fontSizePx)
        return MathMetrics(
            widthPx = measured.widthPx,
            totalHeightPx = measured.totalHeightPx,
        )
    }

    @Composable
    actual fun Render(
        content: MathRenderContent,
        fontSize: TextUnit,
        color: Color,
        modifier: Modifier,
    ) {
        when (content) {
            is MathRenderContent.Native -> {
                val display = content.payload as? DisplayList
                if (display != null) {
                    RaTeX(displayList = display, fontSize = fontSize, modifier = modifier)
                }
            }
            is MathRenderContent.FallbackText -> {
                Text(
                    text = if (content.displayMode) "$$\n${content.latex}\n$$" else "$${content.latex}$",
                    color = color,
                    fontSize = fontSize,
                    fontFamily = FontFamily.Monospace,
                    modifier = modifier,
                )
            }
        }
    }
}

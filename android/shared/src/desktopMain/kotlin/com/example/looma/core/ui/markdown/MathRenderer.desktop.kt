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
import kotlinx.coroutines.CancellationException

actual object MathRenderer {
    private val nativeAvailable: Boolean by lazy {
        try {
            RaTeXEngine.parseBlocking("x", false, Color.Black)
            true
        } catch (_: Throwable) {
            false
        }
    }

    actual fun activeBackend(): MathRenderBackend =
        if (nativeAvailable) MathRenderBackend.RaTeX else MathRenderBackend.Fallback

    actual suspend fun ensureFontsLoaded() {
        if (!nativeAvailable) return
        runCatching { RaTeXFontLoader.ensureLoaded() }
            .onFailure { if (it is CancellationException) throw it }
    }

    actual fun parseOrFallback(
        latex: String,
        displayMode: Boolean,
        color: Color,
    ): MathRenderContent {
        if (!nativeAvailable) {
            return MathRenderContent.FallbackText(latex, displayMode)
        }
        return try {
            MathRenderContent.Native(RaTeXEngine.parseBlocking(latex, displayMode, color))
        } catch (_: Throwable) {
            MathRenderContent.FallbackText(latex, displayMode)
        }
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

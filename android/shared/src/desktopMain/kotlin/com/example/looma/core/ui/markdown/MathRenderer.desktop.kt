package com.example.looma.core.ui.markdown

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.ratex.DisplayList
import io.ratex.RaTeXEngine
import io.ratex.RaTeXFontLoader
import io.ratex.compose.RaTeX
import io.ratex.measure
import java.awt.Color as AwtColor
import java.awt.Insets
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlinx.coroutines.CancellationException
import org.scilab.forge.jlatexmath.TeXConstants
import org.scilab.forge.jlatexmath.TeXFormula

private data class JLaTeXPayload(
    val latex: String,
    val displayMode: Boolean,
    val formula: TeXFormula,
)

private data class BitmapCacheKey(
    val latex: String,
    val displayMode: Boolean,
    val fontSizePxBits: Int,
    val colorArgb: Int,
    val densityBits: Int,
)

actual object MathRenderer {
    private const val MAX_BITMAP_CACHE_ENTRIES = 128

    private val bitmapCache = object : LinkedHashMap<BitmapCacheKey, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BitmapCacheKey, ImageBitmap>): Boolean =
            size > MAX_BITMAP_CACHE_ENTRIES
    }

    private val nativeAvailable: Boolean by lazy {
        try {
            RaTeXEngine.parseBlocking("x", false, Color.Black)
            true
        } catch (_: Throwable) {
            false
        }
    }

    actual fun activeBackend(): MathRenderBackend =
        if (nativeAvailable) MathRenderBackend.RaTeX else MathRenderBackend.JLaTeXMath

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
        if (latex.isBlank()) {
            return MathRenderContent.FallbackText(latex, displayMode)
        }
        if (nativeAvailable) {
            return try {
                MathRenderContent.Native(RaTeXEngine.parseBlocking(latex, displayMode, color))
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                MathRenderContent.FallbackText(latex, displayMode)
            }
        }
        return try {
            val formula = TeXFormula(latex)
            MathRenderContent.Native(JLaTeXPayload(latex, displayMode, formula))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            MathRenderContent.FallbackText(latex, displayMode)
        }
    }

    actual fun measure(
        content: MathRenderContent,
        fontSizePx: Float,
    ): MathMetrics? {
        if (content !is MathRenderContent.Native) return null
        return when (val payload = content.payload) {
            is DisplayList -> {
                val measured = payload.measure(fontSizePx)
                MathMetrics(
                    widthPx = measured.widthPx,
                    totalHeightPx = measured.totalHeightPx,
                )
            }
            is JLaTeXPayload -> {
                runCatching {
                    val icon = createIcon(payload, fontSizePx)
                    val width = icon.iconWidth.toFloat()
                    val height = icon.iconHeight.toFloat()
                    if (width > 0f && height > 0f) MathMetrics(width, height) else null
                }.getOrNull()
            }
            else -> null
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
                when (val payload = content.payload) {
                    is DisplayList -> {
                        RaTeX(displayList = payload, fontSize = fontSize, modifier = modifier)
                    }
                    is JLaTeXPayload -> {
                        val density = LocalDensity.current
                        val resolvedFontSize = if (fontSize == TextUnit.Unspecified) 16.sp else fontSize
                        val fontSizePx = with(density) { resolvedFontSize.toPx() }.coerceAtLeast(1f)
                        val densityScale = density.density.coerceAtLeast(1f)
                        val bitmap = remember(payload.latex, payload.displayMode, fontSizePx, color, densityScale) {
                            renderJLaTeXBitmap(
                                payload = payload,
                                fontSizePx = fontSizePx,
                                color = color,
                                densityScale = densityScale,
                            )
                        }
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = payload.latex,
                                modifier = modifier.size(
                                    width = with(density) { bitmap.width.toDp() },
                                    height = with(density) { bitmap.height.toDp() },
                                ),
                            )
                        } else {
                            FallbackMathText(
                                latex = payload.latex,
                                displayMode = payload.displayMode,
                                fontSize = fontSize,
                                color = color,
                                modifier = modifier,
                            )
                        }
                    }
                }
            }
            is MathRenderContent.FallbackText -> {
                FallbackMathText(
                    latex = content.latex,
                    displayMode = content.displayMode,
                    fontSize = fontSize,
                    color = color,
                    modifier = modifier,
                )
            }
        }
    }

    private fun createIcon(payload: JLaTeXPayload, fontSizePx: Float) =
        payload.formula.createTeXIcon(
            if (payload.displayMode) TeXConstants.STYLE_DISPLAY else TeXConstants.STYLE_TEXT,
            fontSizePx.coerceAtLeast(1f),
        ).apply {
            insets = Insets(0, 0, 0, 0)
        }

    private fun renderJLaTeXBitmap(
        payload: JLaTeXPayload,
        fontSizePx: Float,
        color: Color,
        densityScale: Float,
    ): ImageBitmap? {
        val colorArgb = color.toArgb()
        val key = BitmapCacheKey(
            latex = payload.latex,
            displayMode = payload.displayMode,
            fontSizePxBits = fontSizePx.toBits(),
            colorArgb = colorArgb,
            densityBits = densityScale.toBits(),
        )
        synchronized(bitmapCache) {
            bitmapCache[key]?.let { return it }
        }
        val rendered = runCatching {
            val icon = createIcon(payload, fontSizePx)
            val width = icon.iconWidth
            val height = icon.iconHeight
            if (width <= 0 || height <= 0) return null
            icon.setForeground(AwtColor(colorArgb, true))
            val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            val g2d = image.createGraphics()
            try {
                g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                g2d.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
                icon.paintIcon(null, g2d, 0, 0)
            } finally {
                g2d.dispose()
            }
            image.toComposeImageBitmap()
        }.getOrNull() ?: return null
        synchronized(bitmapCache) {
            bitmapCache[key] = rendered
        }
        return rendered
    }
}

@Composable
private fun FallbackMathText(
    latex: String,
    displayMode: Boolean,
    fontSize: TextUnit,
    color: Color,
    modifier: Modifier,
) {
    Text(
        text = if (displayMode) "$$\n$latex\n$$" else "$$latex$",
        color = color,
        fontSize = fontSize,
        fontFamily = FontFamily.Monospace,
        modifier = modifier,
    )
}

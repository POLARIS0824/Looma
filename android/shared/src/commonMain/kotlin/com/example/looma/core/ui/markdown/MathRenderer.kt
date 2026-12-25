package com.example.looma.core.ui.markdown

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit

enum class MathRenderBackend {
    RaTeX,
    Fallback,
}

sealed interface MathRenderContent {
    data class Native(val payload: Any) : MathRenderContent
    data class FallbackText(val latex: String, val displayMode: Boolean) : MathRenderContent
}

expect object MathRenderer {
    fun activeBackend(): MathRenderBackend
    suspend fun ensureFontsLoaded()
    fun parseOrFallback(latex: String, displayMode: Boolean, color: Color): MathRenderContent

    @Composable
    fun Render(
        content: MathRenderContent,
        fontSize: TextUnit,
        color: Color,
        modifier: Modifier = Modifier,
    )
}

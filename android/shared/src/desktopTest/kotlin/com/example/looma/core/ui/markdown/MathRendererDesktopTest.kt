package com.example.looma.core.ui.markdown

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MathRendererDesktopTest {
    @Test
    fun desktopMathRendererProbesRatexAndFallsBackGracefullyWithoutUnsatisfiedLinkError() = runTest {
        val backend = MathRenderer.activeBackend()
        MathRenderer.ensureFontsLoaded()

        val inlineResult = MathRenderer.parseOrFallback("E = mc^2", displayMode = false, color = Color.Black)
        val blockResult = MathRenderer.parseOrFallback("\\int_0^1 x^2 dx", displayMode = true, color = Color.Black)

        when (backend) {
            MathRenderBackend.RaTeX -> {
                assertTrue(inlineResult is MathRenderContent.Native)
                assertTrue(blockResult is MathRenderContent.Native)
            }
            MathRenderBackend.Fallback -> {
                assertEquals(MathRenderContent.FallbackText("E = mc^2", displayMode = false), inlineResult)
                assertEquals(MathRenderContent.FallbackText("\\int_0^1 x^2 dx", displayMode = true), blockResult)
            }
        }
    }
}

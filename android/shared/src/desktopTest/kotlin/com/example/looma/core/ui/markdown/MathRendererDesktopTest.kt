package com.example.looma.core.ui.markdown

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MathRendererDesktopTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun desktopMathRendererUsesTypesetBackendAndMeasuresPositiveDimensions() = runTest {
        val backend = MathRenderer.activeBackend()
        assertNotEquals(MathRenderBackend.Fallback, backend)
        assertTrue(backend == MathRenderBackend.RaTeX || backend == MathRenderBackend.JLaTeXMath)
        MathRenderer.ensureFontsLoaded()

        val inlineResult = MathRenderer.parseOrFallback("E = mc^2", displayMode = false, color = Color.Black)
        val blockResult = MathRenderer.parseOrFallback("\\int_0^1 x^2 dx", displayMode = true, color = Color.Black)

        assertTrue(inlineResult is MathRenderContent.Native)
        assertTrue(blockResult is MathRenderContent.Native)

        val inlineMetrics = MathRenderer.measure(inlineResult, 16f)
        val blockMetrics = MathRenderer.measure(blockResult, 20f)
        assertNotNull(inlineMetrics)
        assertNotNull(blockMetrics)
        assertTrue(inlineMetrics!!.widthPx > 0f)
        assertTrue(inlineMetrics.totalHeightPx > 0f)
        assertTrue(blockMetrics!!.widthPx > 0f)
        assertTrue(blockMetrics.totalHeightPx > 0f)
    }

    @Test
    fun desktopMathRendererDegradesMalformedLatexToFallbackText() {
        val malformed = "\\definitelyNotACommand{x}"
        val result = MathRenderer.parseOrFallback(malformed, displayMode = false, color = Color.Black)
        assertEquals(MathRenderContent.FallbackText(malformed, displayMode = false), result)
        assertNull(MathRenderer.measure(result, 16f))
    }

    @Test
    fun desktopMathRendererRendersTypesetAndFallbackContentHeadlessAtHiDpi() {
        val formula = MathRenderer.parseOrFallback("\\frac{a+b}{c}", displayMode = true, color = Color.Black)
        val fallback = MathRenderer.parseOrFallback("\\definitelyNotACommand{x}", displayMode = false, color = Color.Black)

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1f)) {
                Column {
                    MathRenderer.Render(
                        content = formula,
                        fontSize = 18.sp,
                        color = Color.Black,
                        modifier = Modifier.testTag("rendered-math"),
                    )
                    MathRenderer.Render(
                        content = fallback,
                        fontSize = 16.sp,
                        color = Color.Black,
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val mathNode = composeRule.onNodeWithTag("rendered-math")
        val bounds = mathNode.getUnclippedBoundsInRoot()
        assertTrue(bounds.right - bounds.left > 0.dp)
        assertTrue(bounds.bottom - bounds.top > 0.dp)
        if (MathRenderer.activeBackend() == MathRenderBackend.JLaTeXMath) {
            assertEquals(listOf("\\frac{a+b}{c}"), mathNode.fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
        }
        composeRule.onNodeWithText("$\\definitelyNotACommand{x}$").assertIsDisplayed()
    }
}

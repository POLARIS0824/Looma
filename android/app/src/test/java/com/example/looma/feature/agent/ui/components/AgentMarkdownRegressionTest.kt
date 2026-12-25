package com.example.looma.feature.agent.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.example.looma.core.ui.markdown.MarkdownDensity
import com.example.looma.core.ui.markdown.MarkdownLayoutPresets
import com.example.looma.core.ui.markdown.MarkdownTheme
import com.example.looma.core.ui.markdown.StreamingMarkdownResult
import com.example.looma.core.ui.markdown.buildMarkdownComponents
import com.mikepenz.markdown.compose.components.MarkdownComponents
import com.mikepenz.markdown.compose.extendedspans.ExtendedSpans
import com.mikepenz.markdown.model.DefaultMarkdownColors
import com.mikepenz.markdown.model.DefaultMarkdownTypography
import com.mikepenz.markdown.model.MarkdownExtendedSpans
import com.mikepenz.markdown.model.markdownAlertColors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AgentMarkdownRegressionTest {
    @Test
    fun `rememberAgentMarkdownState never resets to null between consecutive non-blank updates`() = runBlocking {
        val frameClock = ImmediateFrameClock()
        val recomposer = Recomposer(coroutineContext + frameClock)
        val recomposerJob = launch(frameClock) {
            recomposer.runRecomposeAndApplyChanges()
        }

        var markdown by mutableStateOf("# Title\n\nFirst paragraph.")
        var streaming by mutableStateOf(true)
        val observed = mutableListOf<StreamingMarkdownResult?>()

        val composition = Composition(UnitApplier(), recomposer)
        try {
            composition.setContent {
                val state = rememberAgentMarkdownState(
                    markdown = markdown,
                    isStreaming = streaming,
                )
                observed += state
            }

            awaitCondition {
                observed.lastOrNull() is StreamingMarkdownResult.Ready &&
                    (observed.lastOrNull() as StreamingMarkdownResult.Ready).source == markdown
            }

            val indexAfterFirstReady = observed.indexOfFirst { it is StreamingMarkdownResult.Ready }
            assertTrue(indexAfterFirstReady >= 0)

            val updates = listOf(
                "# Title\n\nFirst paragraph.\n\nSecond paragraph.",
                "# Title\n\nFirst paragraph.\n\nSecond paragraph.\n\nSee [docs][ref].",
                "# Title\n\nFirst paragraph.\n\nSecond paragraph.\n\nSee [docs][ref].\n\n[ref]: https://example.com/docs",
            )
            for (next in updates) {
                Snapshot.withMutableSnapshot { markdown = next }
                awaitCondition {
                    val last = observed.lastOrNull() as? StreamingMarkdownResult.Ready
                    last != null && last.source == next
                }
            }

            Snapshot.withMutableSnapshot { streaming = false }
            awaitCondition {
                val last = observed.lastOrNull() as? StreamingMarkdownResult.Ready
                last != null && last.isFinal && last.source == updates.last()
            }

            val afterFirstReady = observed.drop(indexAfterFirstReady)
            assertTrue(
                "AgentMarkdown reset to null between consecutive non-blank updates: $afterFirstReady",
                afterFirstReady.none { it == null },
            )
            val finalState = observed.last() as StreamingMarkdownResult.Ready
            assertTrue(finalState.isFinal)
            assertEquals("https://example.com/docs", finalState.state.referenceLinkHandler.find("[ref]"))
        } finally {
            composition.dispose()
            recomposer.cancel()
            recomposerJob.join()
        }
    }

    @Test
    fun `rememberAgentMarkdownComponents memoizes across unchanged theme inputs and rebuilds on change`() = runBlocking {
        val frameClock = ImmediateFrameClock()
        val recomposer = Recomposer(coroutineContext + frameClock)
        val recomposerJob = launch(frameClock) {
            recomposer.runRecomposeAndApplyChanges()
        }

        val layout = MarkdownLayoutPresets.forDensity(MarkdownDensity.Comfortable)
        val theme = testMarkdownTheme()
        var checkedText by mutableStateOf(Color.Gray)
        var unrelatedCounter by mutableStateOf(0)
        val buildCount = AtomicInteger(0)
        val captured = mutableListOf<MarkdownComponents>()

        val composition = Composition(UnitApplier(), recomposer)
        try {
            composition.setContent {
                val tick = unrelatedCounter
                val components = rememberAgentMarkdownComponents(
                    layout = layout,
                    theme = theme,
                    checkedText = checkedText,
                    builder = { spec, activeTheme, checked ->
                        buildCount.incrementAndGet()
                        buildMarkdownComponents(
                            layout = spec,
                            theme = activeTheme,
                            showImages = false,
                            checkedText = checked,
                        )
                    },
                )
                if (tick >= 0) {
                    captured += components
                }
            }

            awaitCondition { captured.size >= 1 }
            val first = captured.last()
            assertEquals(1, buildCount.get())

            repeat(5) { step ->
                Snapshot.withMutableSnapshot { unrelatedCounter = step + 1 }
                awaitCondition { captured.size >= step + 2 }
                assertSame(first, captured.last())
            }
            assertEquals(1, buildCount.get())

            Snapshot.withMutableSnapshot { checkedText = Color.DarkGray }
            awaitCondition { buildCount.get() == 2 }
            assertNotNull(captured.last())
            assertNotSame(first, captured.last())
        } finally {
            composition.dispose()
            recomposer.cancel()
            recomposerJob.join()
        }
    }

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(5_000) {
            while (!condition()) {
                Snapshot.sendApplyNotifications()
                delay(10)
            }
        }
    }

    private fun testMarkdownTheme(): MarkdownTheme {
        val style = TextStyle.Default
        return MarkdownTheme(
            colors = DefaultMarkdownColors(
                text = Color.Black,
                codeBackground = Color.LightGray,
                inlineCodeBackground = Color.LightGray,
                dividerColor = Color.Gray,
                tableBackground = Color.Transparent,
                alert = markdownAlertColors(false),
                highlightText = Color.Black,
                highlightBackground = Color.Yellow,
            ),
            typography = DefaultMarkdownTypography(
                h1 = style,
                h2 = style,
                h3 = style,
                h4 = style,
                h5 = style,
                h6 = style,
                text = style,
                code = style,
                inlineCode = style,
                quote = style,
                paragraph = style,
                ordered = style,
                bullet = style,
                list = style,
                textLink = androidx.compose.ui.text.TextLinkStyles(),
                table = style,
                alertTitle = style,
            ),
            codeShape = RoundedCornerShape(8.dp),
            codeBorder = Color.Gray,
            tableShape = RoundedCornerShape(8.dp),
            tableHeader = Color.LightGray,
            blockQuoteContainer = Color.LightGray,
            blockQuoteShape = RoundedCornerShape(8.dp),
            blockQuoteBar = Color.Blue,
            listMarkerColor = Color.Gray,
            extendedSpans = object : MarkdownExtendedSpans {
                override val extendedSpans = @androidx.compose.runtime.Composable { ExtendedSpans() }
            },
        )
    }

    private class UnitApplier : AbstractApplier<Unit>(Unit) {
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    private class ImmediateFrameClock : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            delay(5)
            return onFrame(System.nanoTime())
        }
    }
}

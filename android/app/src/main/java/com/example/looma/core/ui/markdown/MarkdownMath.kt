package com.example.looma.core.ui.markdown

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.TextUnit
import com.example.looma.core.markdown.MathSpan
import com.mikepenz.markdown.model.MarkdownAnnotator
import com.mikepenz.markdown.model.markdownAnnotator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes

internal data class MathRenderState(
    private val spans: List<MathSpan>,
    private val displays: Map<Int, MathRenderContent>,
    val fontSize: TextUnit,
    val color: Color,
) {
    fun span(start: Int): MathSpan? =
        spans.getOrNull(spans.binarySearchBy(start) { it.range.first })

    fun display(start: Int): MathRenderContent? = displays[start]

    fun hasInlineMath(range: IntRange): Boolean =
        inlineMath(range).any()

    fun inlineMath(range: IntRange): Sequence<MathSpan> {
        val index = spans.binarySearchBy(range.first) { it.range.first }
        val start = if (index >= 0) index else -index - 1
        return (start until spans.size).asSequence()
            .map(spans::get)
            .takeWhile { it.range.first <= range.last }
            .filterNot { it.block }
    }

    fun tag(start: Int): String = mathTag(start)

    fun blockDisplay(node: ASTNode): MathRenderContent? {
        val math = node.children.firstOrNull { it.type == GFMElementTypes.BLOCK_MATH } ?: return null
        if (span(math.startOffset)?.block != true) return null
        return displays[math.startOffset]
    }
}

@Composable
internal fun rememberMathRenderState(
    spans: List<MathSpan>,
    fontSize: TextUnit,
    color: Color,
): MathRenderState {
    val cachedDisplays = remember(spans, color) { mathDisplays.forSpans(spans, color) }
    val displayState = remember(spans, color) { mutableStateOf(cachedDisplays) }
    if (cachedDisplays.size < spans.size) {
        LaunchedEffect(spans, color) {
            withContext(Dispatchers.Default) {
                MathRenderer.ensureFontsLoaded()
                val parsed = cachedDisplays.toMutableMap()
                var publishedCount = 0
                fun loadedCount() = parsed.size - cachedDisplays.size
                suspend fun publish() {
                    val displays = parsed.toMap()
                    withContext(Dispatchers.Main) { displayState.value = displays }
                    publishedCount = loadedCount()
                }

                for (span in spans) {
                    ensureActive()
                    if (span.range.first in parsed) continue
                    val display = mathDisplays.get(span.latex, span.display, color)
                        ?: MathRenderer.parseOrFallback(span.latex, span.display, color)
                            .also { mathDisplays.put(span.latex, span.display, color, it) }
                    parsed[span.range.first] = display
                    if (loadedCount() >= publishedCount * 2) {
                        publish()
                    }
                }
                if (loadedCount() > publishedCount) publish()
            }
        }
    }
    val displays = displayState.value

    return remember(spans, displays, fontSize, color) {
        MathRenderState(
            spans = spans,
            displays = displays,
            fontSize = fontSize,
            color = color,
        )
    }
}

@Composable
internal fun rememberMathInlineContent(
    state: MathRenderState,
    fontSize: TextUnit,
    range: IntRange,
    maxWidth: TextUnit? = null,
): Map<String, InlineTextContent> {
    val density = LocalDensity.current
    val fontSizePx = with(density) { fontSize.toPx() }
    return remember(state, fontSize, fontSizePx, density, range, maxWidth) {
        buildMap {
            state.inlineMath(range).forEach { span ->
                val start = span.range.first
                val display = state.display(start) ?: return@forEach
                val measured = MathRenderer.measure(display, fontSizePx) ?: return@forEach
                val formulaWidth = with(density) { measured.widthPx.toSp() }
                val placeholderWidth = when {
                    maxWidth == null || formulaWidth <= maxWidth -> formulaWidth
                    else -> maxWidth
                }
                put(
                    mathTag(start),
                    InlineTextContent(
                        Placeholder(
                            width = placeholderWidth,
                            height = with(density) { measured.totalHeightPx.toSp() },
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        ),
                    ) { _ ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            MathRenderer.Render(
                                content = display,
                                fontSize = fontSize,
                                color = state.color,
                            )
                        }
                    },
                )
            }
        }
    }
}

internal fun mathAnnotator(state: MathRenderState): MarkdownAnnotator =
    markdownAnnotator(config = defaultAnnotatorConfig) { content, child ->
        if (child.type != GFMElementTypes.INLINE_MATH && child.type != GFMElementTypes.BLOCK_MATH) {
            return@markdownAnnotator false
        }
        val span = state.span(child.startOffset) ?: return@markdownAnnotator false
        if (span.block || state.display(span.range.first) !is MathRenderContent.Native) return@markdownAnnotator false
        appendInlineContent(state.tag(span.range.first), content.substring(span.range))
        true
    }

@Composable
internal fun MathBlock(
    display: MathRenderContent,
    fontSize: TextUnit,
    color: Color,
    padding: PaddingValues,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(padding)
            .horizontalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        MathRenderer.Render(
            content = display,
            fontSize = fontSize,
            color = color,
        )
    }
}

private fun mathTag(start: Int): String ="looma-math-$start"

private object mathDisplays {
    private const val MAX_ENTRIES = 64
    private data class Key(val latex: String, val display: Boolean, val color: Color)

    private val entries = object : LinkedHashMap<Key, MathRenderContent>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, MathRenderContent>) =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun forSpans(spans: List<MathSpan>, color: Color): Map<Int, MathRenderContent> = buildMap {
        for (span in spans) {
            val display = mathDisplays.entries[Key(span.latex, span.display, color)] ?: continue
            put(span.range.first, display)
        }
    }

    @Synchronized
    fun get(latex: String, display: Boolean, color: Color): MathRenderContent? = entries[Key(latex, display, color)]

    @Synchronized
    fun put(latex: String, display: Boolean, color: Color, content: MathRenderContent) {
        entries[Key(latex, display, color)] = content
    }
}

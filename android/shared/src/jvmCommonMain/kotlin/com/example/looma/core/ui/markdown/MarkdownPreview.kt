package com.example.looma.core.ui.markdown

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import com.example.looma.core.ui.theme.LoomaPreviewTypography
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.markdown.LoomaMarkdownFlavour
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.parseMarkdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.intellij.markdown.MarkdownElementTypes

/**
 * 用于笔记列表或卡片摘要的轻量预览组件，默认使用 Compact 密度
 */
@Composable
fun MarkdownPreview(
    markdown: String,
    density: MarkdownDensity = MarkdownDensity.Compact,
    modifier: Modifier = Modifier,
    typography: LoomaPreviewTypography? = null,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    onSelectedContainer: Boolean = false,
    showImages: Boolean = false,
) {
    if (markdown.isBlank()) return
    val inspection = LocalInspectionMode.current
    val cached = if (inspection) {
        remember(markdown) { parsePreview(markdown) }
    } else {
        markdownPreviewCache.get(markdown)
    }
    var parsed by remember(markdown, inspection) {
        mutableStateOf(cached)
    }
    if (!inspection && cached == null && parsed == null) {
        LaunchedEffect(markdown) {
            parsed = markdownPreviewCache.get(markdown) ?: markdownPreviewCache.load(markdown)
        }
    }
    val state = cached ?: parsed ?: return

    val layout = MarkdownLayoutPresets.forDensity(density)
    val baseStyle = when {
        typography != null -> typography.body
        density == MarkdownDensity.Comfortable -> LoomaTokens.type.noteBody
        else -> MaterialTheme.typography.bodySmall
    }
    val theme = markdownTheme(
        base = baseStyle,
        density = density,
        preview = typography,
        textColor = textColor,
        onSelectedContainer = onSelectedContainer,
    )
    val components = remember(
        layout,
        theme.colors.codeBackground,
        theme.colors.inlineCodeBackground,
        theme.colors.dividerColor,
        theme.colors.tableBackground,
        theme.codeShape,
        theme.codeBorder,
        theme.tableShape,
        theme.tableHeader,
        theme.blockQuoteContainer,
        theme.blockQuoteShape,
        theme.blockQuoteBar,
        theme.listMarkerColor,
        showImages,
    ) {
        buildMarkdownComponents(
            layout = layout,
            theme = theme,
            showImages = showImages,
        )
    }

    val uriHandler = rememberSafeExternalUriHandler()
    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        Markdown(
            state = state,
            imageTransformer = InlineMarkdownImageTransformer,
            annotator = if (showImages) defaultMarkdownAnnotator else previewMarkdownAnnotator,
            colors = theme.colors,
            typography = theme.typography,
            padding = zeroMarkdownPadding(),
            extendedSpans = theme.extendedSpans,
            components = components,
            modifier = modifier.fillMaxWidth(),
            success = { successState, activeComponents, bodyModifier ->
                val plannedBlocks = remember(successState.node, layout, showImages) {
                    planDocumentBlocks(successState.node.children, layout, showImages = showImages)
                }
                Column(modifier = bodyModifier) {
                    for (planned in plannedBlocks) {
                        RenderPlannedMarkdownBlock(
                            planned = planned,
                            components = activeComponents,
                            content = successState.content,
                        )
                    }
                }
            },
        )
    }
}

private val markdownPreviewCache = MarkdownPreviewCache(capacity = 128)

suspend fun warmMarkdownPreview(markdown: String) {
    if (markdown.isNotBlank()) markdownPreviewCache.load(markdown)
}

internal class MarkdownPreviewCache(private val capacity: Int) {
    private val states = LinkedHashMap<String, State.Success>(capacity, 0.75f, true)
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)

    fun get(markdown: String): State.Success? = synchronized(states) { states[markdown] }

    suspend fun load(markdown: String): State = withContext(dispatcher) {
        get(markdown) ?: parsePreview(markdown).also { state ->
            if (state is State.Success) synchronized(states) {
                states[markdown] = state
                if (states.size > capacity) states.remove(states.keys.first())
            }
        }
    }
}

private fun parsePreview(markdown: String): State =
    parseMarkdown(content = markdown, flavour = LoomaMarkdownFlavour)

private val defaultMarkdownAnnotator = markdownAnnotator(config = defaultAnnotatorConfig)

internal val previewMarkdownAnnotator =
    markdownAnnotator(config = defaultAnnotatorConfig) { _, node ->
        node.type == MarkdownElementTypes.IMAGE
    }

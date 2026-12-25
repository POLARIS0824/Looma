package com.example.looma.feature.agent.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import com.example.looma.core.ui.markdown.InlineMarkdownImageTransformer
import com.example.looma.core.ui.markdown.MarkdownDensity
import com.example.looma.core.ui.markdown.MarkdownLayoutPresets
import com.example.looma.core.ui.markdown.MarkdownLayoutSpec
import com.example.looma.core.ui.markdown.MarkdownTheme
import com.example.looma.core.ui.markdown.RenderPlannedMarkdownBlock
import com.example.looma.core.ui.markdown.StreamingMarkdownResult
import com.example.looma.core.ui.markdown.StreamingMarkdownSession
import com.example.looma.core.ui.markdown.buildMarkdownComponents
import com.example.looma.core.ui.markdown.markdownTheme
import com.example.looma.core.ui.markdown.planDocumentBlocks
import com.example.looma.core.ui.markdown.rememberSafeExternalUriHandler
import com.example.looma.core.ui.markdown.zeroMarkdownPadding
import com.example.looma.core.ui.theme.LoomaTokens
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.compose.components.MarkdownComponents
import kotlinx.coroutines.flow.MutableStateFlow

internal fun retainAgentMarkdownResult(
    previous: StreamingMarkdownResult?,
    incoming: StreamingMarkdownResult?,
): StreamingMarkdownResult? = incoming ?: previous

@Composable
internal fun rememberAgentMarkdownComponents(
    layout: MarkdownLayoutSpec,
    theme: MarkdownTheme,
    checkedText: Color,
    builder: (MarkdownLayoutSpec, MarkdownTheme, Color) -> MarkdownComponents = { spec, activeTheme, checked ->
        buildMarkdownComponents(
            layout = spec,
            theme = activeTheme,
            showImages = false,
            checkedText = checked,
        )
    },
): MarkdownComponents = remember(
    layout,
    theme,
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
    checkedText,
) {
    builder(layout, theme, checkedText)
}

@Composable
internal fun rememberAgentMarkdownState(
    markdown: String,
    isStreaming: Boolean,
    session: StreamingMarkdownSession = remember { StreamingMarkdownSession() },
): StreamingMarkdownResult? {
    val inputs = remember(session) { MutableStateFlow(markdown to isStreaming) }
    SideEffect {
        inputs.value = markdown to isStreaming
    }
    var rendered by remember(session) { mutableStateOf<StreamingMarkdownResult?>(null) }

    LaunchedEffect(session) {
        inputs.collect { (text, streaming) ->
            if (text.isBlank()) return@collect
            val current = rendered
            if (!streaming && current is StreamingMarkdownResult.Ready && current.isFinal && current.source == text) {
                return@collect
            }
            val next = if (streaming) {
                session.update(text)
            } else {
                session.finalize(text)
            }
            rendered = retainAgentMarkdownResult(rendered, next)
        }
    }
    return rendered
}

@Composable
internal fun AgentMarkdown(
    markdown: String,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
) {
    if (markdown.isBlank()) return
    val current = rememberAgentMarkdownState(
        markdown = markdown,
        isStreaming = isStreaming,
    )
    val ready = current as? StreamingMarkdownResult.Ready
    if (ready == null) {
        if (current is StreamingMarkdownResult.Failed) {
            Text(
                text = markdown,
                modifier = modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        return
    }
    val layout = MarkdownLayoutPresets.forDensity(MarkdownDensity.Comfortable)
    val theme = markdownTheme(
        base = LoomaTokens.type.noteBody,
        density = MarkdownDensity.Comfortable,
    )
    val checkedText = MaterialTheme.colorScheme.onSurfaceVariant
    val components = rememberAgentMarkdownComponents(
        layout = layout,
        theme = theme,
        checkedText = checkedText,
    )
    val uriHandler = rememberSafeExternalUriHandler()
    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        Markdown(
            state = ready.state,
            imageTransformer = InlineMarkdownImageTransformer,
            colors = theme.colors,
            typography = theme.typography,
            padding = zeroMarkdownPadding(),
            extendedSpans = theme.extendedSpans,
            components = components,
            modifier = modifier.fillMaxWidth(),
            success = { state, activeComponents, bodyModifier ->
                val blocks = remember(state.node, layout) {
                    planDocumentBlocks(state.node.children, layout, showImages = false)
                }
                Column(modifier = bodyModifier) {
                    for (block in blocks) {
                        if (!block.visible) continue
                        key(block.node.startOffset) {
                            RenderPlannedMarkdownBlock(
                                planned = block,
                                components = activeComponents,
                                content = state.content,
                            )
                        }
                    }
                }
            },
        )
    }
}

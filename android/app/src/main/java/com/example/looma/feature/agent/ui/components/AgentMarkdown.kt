package com.example.looma.feature.agent.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import com.example.looma.core.ui.markdown.InlineMarkdownImageTransformer
import com.example.looma.core.ui.markdown.MarkdownDensity
import com.example.looma.core.ui.markdown.MarkdownLayoutPresets
import com.example.looma.core.ui.markdown.PreparedMarkdown
import com.example.looma.core.ui.markdown.RenderPlannedMarkdownBlock
import com.example.looma.core.ui.markdown.buildMarkdownComponents
import com.example.looma.core.ui.markdown.markdownTheme
import com.example.looma.core.ui.markdown.planDocumentBlocks
import com.example.looma.core.ui.markdown.prepareMarkdown
import com.example.looma.core.ui.markdown.rememberSafeExternalUriHandler
import com.example.looma.core.ui.markdown.zeroMarkdownPadding
import com.example.looma.core.ui.theme.LoomaTokens
import com.mikepenz.markdown.compose.Markdown

@Composable
internal fun AgentMarkdown(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    if (markdown.isBlank()) return
    val prepared by produceState<PreparedMarkdown?>(initialValue = null, markdown) {
        value = prepareMarkdown(markdown)
    }
    val ready = when (val result = prepared) {
        is PreparedMarkdown.Ready -> result
        is PreparedMarkdown.Opening -> result.preview
        else -> null
    }
    if (ready == null) {
        if (prepared is PreparedMarkdown.Failed) {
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
    val components = buildMarkdownComponents(
        layout = layout,
        theme = theme,
        showImages = false,
        checkedText = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        RenderPlannedMarkdownBlock(
                            planned = block,
                            components = activeComponents,
                            content = state.content,
                        )
                    }
                }
            },
        )
    }
}

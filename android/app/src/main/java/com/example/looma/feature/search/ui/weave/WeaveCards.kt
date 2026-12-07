@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.looma.feature.search.ui.weave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.looma.R
import com.example.looma.core.ui.markdown.MarkdownDensity
import com.example.looma.core.ui.markdown.MarkdownPreview
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.search.domain.WeaveMatchSource
import com.example.looma.feature.search.domain.WeaveSemanticStatus
import com.example.looma.feature.search.domain.WeaveSuggestion
import com.example.looma.feature.search.domain.trimExcerpt
import kotlin.math.roundToInt

@Composable
internal fun SemanticStatusBanner(
    status: WeaveSemanticStatus,
    onAction: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isNeutral = status == WeaveSemanticStatus.Ready || status == WeaveSemanticStatus.Unavailable
    val containerColor = if (isNeutral) scheme.surfaceContainerHigh else scheme.tertiaryContainer
    val contentColor = if (isNeutral) scheme.onSurfaceVariant else scheme.onTertiaryContainer
    val iconRes = when (status) {
        WeaveSemanticStatus.Ready -> R.drawable.ic_sparkle
        WeaveSemanticStatus.Failed -> R.drawable.ic_warning
        else -> R.drawable.ic_info
    }
    val messageRes = when (status) {
        WeaveSemanticStatus.Ready -> R.string.weave_status_hybrid
        WeaveSemanticStatus.Partial -> R.string.weave_status_partial
        WeaveSemanticStatus.ModelMissing -> R.string.weave_status_model_missing
        WeaveSemanticStatus.ModelDownloading -> R.string.weave_status_model_downloading
        WeaveSemanticStatus.IndexMissing -> R.string.weave_status_index_missing
        WeaveSemanticStatus.Indexing -> R.string.weave_status_indexing
        WeaveSemanticStatus.Unavailable -> R.string.weave_status_unavailable
        WeaveSemanticStatus.Failed -> R.string.weave_status_failed
    }
    val actionRes = when (status) {
        WeaveSemanticStatus.Ready, WeaveSemanticStatus.Unavailable -> null
        WeaveSemanticStatus.ModelMissing -> R.string.weave_download_model
        WeaveSemanticStatus.IndexMissing -> R.string.weave_build_index
        WeaveSemanticStatus.ModelDownloading,
        WeaveSemanticStatus.Indexing,
        WeaveSemanticStatus.Partial,
        WeaveSemanticStatus.Failed,
        -> R.string.weave_open_semantic_settings
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(
                start = 16.dp,
                end = if (actionRes != null) 8.dp else 16.dp,
                top = 12.dp,
                bottom = 12.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(messageRes),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            if (actionRes != null) {
                TextButton(
                    onClick = onAction,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
                ) {
                    Text(stringResource(actionRes))
                }
            }
        }
    }
}

@Composable
internal fun WeaveSuggestionCard(
    item: WeaveSuggestion,
    isExpandedProvider: () -> Boolean,
    onToggleExpand: () -> Unit,
    onTogglePin: () -> Unit,
    onHide: () -> Unit,
    onOpenNote: () -> Unit,
    onPreviewInsert: () -> Unit,
) {
    val expanded by remember(isExpandedProvider) { derivedStateOf(isExpandedProvider) }
    val metadata = remember(item.targetId.path.relativePath, item.section) {
        val folder = item.targetId.path.relativePath.substringBeforeLast('/', "")
        listOf(folder, item.section).filter { it.isNotBlank() }.joinToString(" · ")
    }
    val keywordsText = remember(item.keywords) {
        if (item.keywords.isNotEmpty()) item.keywords.joinToString(" · ") else ""
    }
    val tagsText = remember(item.tags) {
        if (item.tags.isNotEmpty()) item.tags.joinToString(" ") { "#$it" } else ""
    }
    Card(
        shape = MaterialTheme.shapes.largeIncreased,
        colors = CardDefaults.cardColors(containerColor = LoomaTokens.colors.card),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onToggleExpand,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(if (expanded) R.drawable.ic_arrow_up else R.drawable.ic_arrow_down),
                        contentDescription = stringResource(
                            if (expanded) R.string.weave_collapse_preview else R.string.weave_expand_preview,
                        ),
                    )
                }
                Box {
                    var menuOpen by remember(item.targetId) { mutableStateOf(false) }
                    IconButton(
                        onClick = { menuOpen = true },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_more_vert),
                            contentDescription = stringResource(R.string.weave_more_actions),
                        )
                    }
                    DropdownMenuPopup(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
                            DropdownMenuItem(
                                shape = MenuDefaults.itemShape(0, 2).shape,
                                text = {
                                    Text(
                                        stringResource(
                                            if (item.pinned) R.string.weave_unpin else R.string.weave_pin,
                                        ),
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onTogglePin()
                                },
                            )
                            DropdownMenuItem(
                                shape = MenuDefaults.itemShape(1, 2).shape,
                                text = { Text(stringResource(R.string.weave_hide)) },
                                onClick = {
                                    menuOpen = false
                                    onHide()
                                },
                            )
                        }
                    }
                }
            }
            if (metadata.isNotEmpty()) {
                Text(
                    text = metadata,
                    style = LoomaTokens.type.cardMeta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ConnectionProvenanceRow(item)
            if (keywordsText.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.weave_keywords, keywordsText),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (tagsText.isNotEmpty()) {
                Text(
                    text = tagsText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (item.keywords.isEmpty() && item.tags.isEmpty() && item.matchedTitle) {
                Text(
                    text = stringResource(R.string.weave_matched_title),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded && item.excerpt.isNotBlank()) {
                WeaveExcerptBox(item.excerpt)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(
                    onClick = onOpenNote,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.weave_open_note))
                }
                if (!item.alreadyLinked) {
                    FilledTonalButton(
                        onClick = onPreviewInsert,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.weave_preview_insert))
                    }
                }
            }
        }
    }
}

@Composable
internal fun WeaveInsertPreview(
    proposal: WeaveSuggestion,
    applying: Boolean,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = stringResource(R.string.weave_preview_target),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(
            shape = MaterialTheme.shapes.largeIncreased,
            colors = CardDefaults.cardColors(containerColor = LoomaTokens.colors.card),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = proposal.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ConnectionProvenanceRow(proposal)
                if (proposal.excerpt.isNotBlank()) {
                    WeaveExcerptBox(proposal.excerpt)
                }
            }
        }

        Text(
            text = stringResource(R.string.weave_preview_location_end),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            color = LoomaTokens.colors.cardInset,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val linkColor = MaterialTheme.colorScheme.primary
            val linkBackground = MaterialTheme.colorScheme.primaryContainer
            val annotated = remember(proposal.reference, linkColor, linkBackground) {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = linkColor, background = linkBackground)) {
                        append("[[${proposal.reference}]]")
                    }
                }
            }
            Text(
                text = annotated,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(12.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(
                onClick = onBack,
                enabled = !applying,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.weave_back))
            }
            Button(
                enabled = !applying,
                shapes = ButtonDefaults.shapes(),
                onClick = onConfirm,
            ) {
                Text(stringResource(R.string.weave_insert))
            }
        }
    }
}

@Composable
internal fun WeaveExcerptBox(excerpt: String) {
    val trimmed = remember(excerpt) { trimExcerpt(excerpt, 420) }
    Surface(
        color = LoomaTokens.colors.cardInset,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        MarkdownPreview(
            markdown = trimmed,
            density = MarkdownDensity.Compact,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .heightIn(max = 180.dp)
                .clipToBounds(),
        )
    }
}

@Composable
private fun ConnectionProvenanceRow(item: WeaveSuggestion) {
    val scheme = MaterialTheme.colorScheme
    val sourceContainer = when (item.matchSource) {
        WeaveMatchSource.Hybrid -> scheme.primaryContainer
        WeaveMatchSource.Semantic -> scheme.secondaryContainer
        WeaveMatchSource.Lexical -> scheme.tertiaryContainer
    }
    val sourceContent = when (item.matchSource) {
        WeaveMatchSource.Hybrid -> scheme.onPrimaryContainer
        WeaveMatchSource.Semantic -> scheme.onSecondaryContainer
        WeaveMatchSource.Lexical -> scheme.onTertiaryContainer
    }
    val sourceLabel = when (item.matchSource) {
        WeaveMatchSource.Hybrid -> R.string.weave_source_hybrid
        WeaveMatchSource.Semantic -> R.string.weave_source_semantic
        WeaveMatchSource.Lexical -> R.string.weave_source_lexical
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (item.pinned) {
            WeaveMetaChip(
                text = stringResource(R.string.weave_pinned),
                containerColor = scheme.primaryContainer,
                contentColor = scheme.onPrimaryContainer,
            )
        }
        WeaveMetaChip(
            text = stringResource(sourceLabel),
            containerColor = sourceContainer,
            contentColor = sourceContent,
        )
        item.similarity?.let { sim ->
            WeaveMetaChip(
                text = stringResource(R.string.weave_similarity_percent, (sim.coerceIn(0.0, 1.0) * 100).roundToInt()),
                containerColor = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurfaceVariant,
            )
        }
        if (item.alreadyLinked) {
            WeaveMetaChip(
                text = stringResource(R.string.weave_already_linked),
                containerColor = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun WeaveMetaChip(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = LoomaTokens.type.cardMeta,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

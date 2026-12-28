package com.example.looma.feature.search.ui.weave

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.graphicsLayer
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_check
import com.example.looma.shared.resources.ic_expand_more
import com.example.looma.shared.resources.ic_info
import com.example.looma.shared.resources.ic_more_vert
import com.example.looma.shared.resources.ic_sparkle
import com.example.looma.shared.resources.ic_warning
import com.example.looma.shared.resources.weave_already_linked
import com.example.looma.shared.resources.weave_back
import com.example.looma.shared.resources.weave_build_index
import com.example.looma.shared.resources.weave_collapse_preview
import com.example.looma.shared.resources.weave_download_model
import com.example.looma.shared.resources.weave_expand_preview
import com.example.looma.shared.resources.weave_hide
import com.example.looma.shared.resources.weave_insert
import com.example.looma.shared.resources.weave_link_action
import com.example.looma.shared.resources.weave_more_actions
import com.example.looma.shared.resources.weave_open
import com.example.looma.shared.resources.weave_open_semantic_settings
import com.example.looma.shared.resources.weave_pin
import com.example.looma.shared.resources.weave_pinned
import com.example.looma.shared.resources.weave_preview_location_end
import com.example.looma.shared.resources.weave_preview_target
import com.example.looma.shared.resources.weave_reason_content
import com.example.looma.shared.resources.weave_reason_mentioned
import com.example.looma.shared.resources.weave_reason_section
import com.example.looma.shared.resources.weave_status_failed
import com.example.looma.shared.resources.weave_status_hybrid
import com.example.looma.shared.resources.weave_status_index_missing
import com.example.looma.shared.resources.weave_status_indexing
import com.example.looma.shared.resources.weave_status_model_downloading
import com.example.looma.shared.resources.weave_status_model_missing
import com.example.looma.shared.resources.weave_status_partial
import com.example.looma.shared.resources.weave_status_unavailable
import com.example.looma.shared.resources.weave_unpin
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.core.ui.markdown.MarkdownDensity
import com.example.looma.core.ui.markdown.MarkdownPreview
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.search.domain.WeaveMatchSource
import com.example.looma.feature.search.domain.WeaveSemanticStatus
import com.example.looma.feature.search.domain.WeaveSuggestion
import com.example.looma.feature.search.domain.trimExcerpt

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
        WeaveSemanticStatus.Ready -> Res.drawable.ic_sparkle
        WeaveSemanticStatus.Failed -> Res.drawable.ic_warning
        else -> Res.drawable.ic_info
    }
    val messageRes = when (status) {
        WeaveSemanticStatus.Ready -> Res.string.weave_status_hybrid
        WeaveSemanticStatus.Partial -> Res.string.weave_status_partial
        WeaveSemanticStatus.ModelMissing -> Res.string.weave_status_model_missing
        WeaveSemanticStatus.ModelDownloading -> Res.string.weave_status_model_downloading
        WeaveSemanticStatus.IndexMissing -> Res.string.weave_status_index_missing
        WeaveSemanticStatus.Indexing -> Res.string.weave_status_indexing
        WeaveSemanticStatus.Unavailable -> Res.string.weave_status_unavailable
        WeaveSemanticStatus.Failed -> Res.string.weave_status_failed
    }
    val actionRes = when (status) {
        WeaveSemanticStatus.Ready, WeaveSemanticStatus.Unavailable -> null
        WeaveSemanticStatus.ModelMissing -> Res.string.weave_download_model
        WeaveSemanticStatus.IndexMissing -> Res.string.weave_build_index
        WeaveSemanticStatus.ModelDownloading,
        WeaveSemanticStatus.Indexing,
        WeaveSemanticStatus.Partial,
        WeaveSemanticStatus.Failed,
        -> Res.string.weave_open_semantic_settings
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
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Card(
        shape = MaterialTheme.shapes.largeIncreased,
        colors = CardDefaults.cardColors(containerColor = LoomaTokens.colors.card),
        modifier = modifier.fillMaxWidth(),
    ) {
        if (item.alreadyLinked) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_check),
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (item.pinned) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_sparkle),
                                contentDescription = stringResource(Res.string.weave_pinned),
                                tint = scheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = stringResource(Res.string.weave_already_linked),
                        style = LoomaTokens.type.cardMeta,
                        color = scheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = onOpenNote,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(Res.string.weave_open))
                }
                WeaveCardOverflowMenu(
                    targetId = item.targetId,
                    pinned = item.pinned,
                    onTogglePin = onTogglePin,
                    onHide = onHide,
                )
            }
            return@Card
        }

        val expanded by remember(isExpandedProvider) { derivedStateOf(isExpandedProvider) }
        val arrowRotation = animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "weaveExpandRotation",
        )
        val subtitle = weaveSuggestionSubtitle(item)

        Column(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (item.pinned) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_sparkle),
                                contentDescription = stringResource(Res.string.weave_pinned),
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (item.excerpt.isNotBlank()) {
                    IconButton(
                        onClick = onToggleExpand,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_expand_more),
                            contentDescription = stringResource(
                                if (expanded) Res.string.weave_collapse_preview else Res.string.weave_expand_preview,
                            ),
                            modifier = Modifier.graphicsLayer { rotationZ = arrowRotation.value },
                        )
                    }
                }
                WeaveCardOverflowMenu(
                    targetId = item.targetId,
                    pinned = item.pinned,
                    onTogglePin = onTogglePin,
                    onHide = onHide,
                )
            }

            if (expanded && item.excerpt.isNotBlank()) {
                WeaveExcerptQuote(
                    excerpt = item.excerpt,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onOpenNote,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text(stringResource(Res.string.weave_open))
                }
                FilledTonalButton(
                    onClick = onPreviewInsert,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Text(stringResource(Res.string.weave_link_action))
                }
            }
        }
    }
}

@Composable
private fun WeaveCardOverflowMenu(
    targetId: NoteId,
    pinned: Boolean,
    onTogglePin: () -> Unit,
    onHide: () -> Unit,
) {
    Box {
        var menuOpen by remember(targetId) { mutableStateOf(false) }
        IconButton(
            onClick = { menuOpen = true },
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_more_vert),
                contentDescription = stringResource(Res.string.weave_more_actions),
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
                                if (pinned) Res.string.weave_unpin else Res.string.weave_pin,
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
                    text = { Text(stringResource(Res.string.weave_hide)) },
                    onClick = {
                        menuOpen = false
                        onHide()
                    },
                )
            }
        }
    }
}

@Composable
private fun weaveSuggestionSubtitle(item: WeaveSuggestion): String {
    val folder = remember(item.targetId.path.relativePath) {
        item.targetId.path.relativePath.substringBeforeLast('/', "")
    }
    val reason = when {
        item.section.isNotBlank() -> stringResource(Res.string.weave_reason_section, item.section)
        item.excerpt.isNotBlank() -> stringResource(Res.string.weave_reason_content)
        item.matchedTitle -> stringResource(Res.string.weave_reason_mentioned)
        else -> ""
    }
    val tags = remember(item.tags) {
        item.tags.take(2).joinToString(" ") { "#$it" }
    }
    return listOf(folder, reason, tags)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}

@Composable
internal fun WeaveInsertPreview(
    proposal: WeaveSuggestion,
    applying: Boolean,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subtitle = weaveSuggestionSubtitle(proposal)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(Res.string.weave_preview_target),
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
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = proposal.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (proposal.excerpt.isNotBlank()) {
                    WeaveExcerptQuote(proposal.excerpt)
                }
            }
        }

        Text(
            text = stringResource(Res.string.weave_preview_location_end),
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
                Text(stringResource(Res.string.weave_back))
            }
            Button(
                enabled = !applying,
                shapes = ButtonDefaults.shapes(),
                onClick = onConfirm,
            ) {
                Text(stringResource(Res.string.weave_insert))
            }
        }
    }
}

@Composable
internal fun WeaveExcerptQuote(
    excerpt: String,
    modifier: Modifier = Modifier,
) {
    val trimmed = remember(excerpt) { trimExcerpt(excerpt, 320) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = MaterialTheme.shapes.extraSmall,
                ),
        )
        MarkdownPreview(
            markdown = trimmed,
            density = MarkdownDensity.Compact,
            modifier = Modifier
                .weight(1f)
                .heightIn(max = 160.dp)
                .clipToBounds(),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SemanticStatusBannerPreview() {
    LoomaTheme(dynamicColor = false) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SemanticStatusBanner(
                status = WeaveSemanticStatus.Ready,
                onAction = {},
            )
            SemanticStatusBanner(
                status = WeaveSemanticStatus.IndexMissing,
                onAction = {},
            )
            SemanticStatusBanner(
                status = WeaveSemanticStatus.Failed,
                onAction = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun WeaveSuggestionCardPreview() {
    LoomaTheme(dynamicColor = false) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WeaveSuggestionCard(
                item = WeaveSuggestion(
                    targetId = NoteId(
                        vaultId = VaultId("preview-vault"),
                        path = NotePath("Research/Knowledge Graph.md"),
                    ),
                    title = "Knowledge Graph Linking",
                    reference = "Research/Knowledge Graph",
                    excerpt = "Combine **lexical** matching with semantic passage vectors to surface related notes while writing.",
                    section = "Hybrid Retrieval",
                    anchor = null,
                    similarity = 0.86,
                    tags = setOf("pkm", "retrieval"),
                    keywords = listOf("semantic", "wikilink"),
                    matchedTitle = true,
                    matchSource = WeaveMatchSource.Hybrid,
                    alreadyLinked = false,
                    pinned = true,
                ),
                isExpandedProvider = { true },
                onToggleExpand = {},
                onTogglePin = {},
                onHide = {},
                onOpenNote = {},
                onPreviewInsert = {},
            )
            WeaveSuggestionCard(
                item = WeaveSuggestion(
                    targetId = NoteId(
                        vaultId = VaultId("preview-vault"),
                        path = NotePath("Daily Notes.md"),
                    ),
                    title = "Daily Notes",
                    reference = "Daily Notes",
                    excerpt = "",
                    section = "",
                    anchor = null,
                    similarity = null,
                    tags = emptySet(),
                    keywords = emptyList(),
                    matchedTitle = true,
                    matchSource = WeaveMatchSource.Lexical,
                    alreadyLinked = true,
                    pinned = false,
                ),
                isExpandedProvider = { false },
                onToggleExpand = {},
                onTogglePin = {},
                onHide = {},
                onOpenNote = {},
                onPreviewInsert = {},
            )
        }
    }
}

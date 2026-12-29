package com.example.looma.feature.search.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.items as gridItems
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_open_note_label
import com.example.looma.shared.resources.home_recent_searches
import com.example.looma.shared.resources.home_search_hint
import com.example.looma.shared.resources.home_search_no_match
import com.example.looma.shared.resources.home_semantic_hint
import com.example.looma.shared.resources.ic_search
import com.example.looma.core.ui.components.DelayedLoadingIndicator
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.core.ui.components.rememberDelayedVisibility
import com.example.looma.core.ui.notecard.NoteCard
import com.example.looma.core.ui.notecard.NoteGrid
import com.example.looma.core.ui.notecard.NoteGridDefaults
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.search.domain.SearchMatch

@Composable
internal fun HomeSearchResults(
    query: String,
    results: List<HomeSearchResult>,
    isGridMode: Boolean,
    onNoteClick: (HomeSearchResult) -> Unit,
    recentSearches: List<String> = emptyList(),
    onRecentSearchClick: (String) -> Unit = {},
    isSearching: Boolean = false,
    semanticSearch: Boolean = false,
) {
    val margin = NoteGridDefaults.margin()
    val bottomInsets = WindowInsets.navigationBars.union(WindowInsets.ime)
    val density = LocalDensity.current
    when {
        query.isBlank() && recentSearches.isNotEmpty() -> {
            val recentContentPadding = remember(bottomInsets, density) {
                BottomInsetPaddingValues(
                    base = PaddingValues(bottom = 24.dp),
                    insets = bottomInsets,
                    density = density,
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = recentContentPadding,
            ) {
                item(key = "recent-searches-header", contentType = "recent-header") {
                    SectionHeader(
                        title = stringResource(Res.string.home_recent_searches),
                        parentSpacing = RecentSearchItemInset,
                        modifier = Modifier.padding(horizontal = margin).padding(top = 8.dp),
                    )
                }
                items(
                    items = recentSearches,
                    key = { it },
                    contentType = { "recent-query" },
                ) { search ->
                    ListItem(
                        onClick = { onRecentSearchClick(search) },
                        leadingContent = {
                            Icon(
                                painter = painterResource(Res.drawable.ic_search),
                                contentDescription = null,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = search,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        query.isBlank() -> HomeSearchHint(
            stringResource(if (semanticSearch) Res.string.home_semantic_hint else Res.string.home_search_hint),
        )

        isSearching -> Box(
            Modifier.fillMaxWidth().padding(top = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            DelayedLoadingIndicator(loading = true)
        }

        results.isEmpty() -> SearchDelayedContent {
            HomeSearchHint(stringResource(Res.string.home_search_no_match))
        }

        else -> {
            val primaryContainer = MaterialTheme.colorScheme.primaryContainer
            val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
            val highlight = remember(onPrimaryContainer, primaryContainer) {
                SpanStyle(
                    color = onPrimaryContainer,
                    background = primaryContainer,
                )
            }
            val openLabel = stringResource(Res.string.home_open_note_label)
            val cardMetaStyle = LoomaTokens.type.cardMeta
            val notePreviewBodyStyle = LoomaTokens.type.notePreview.body
            val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
            val baseContentPadding = NoteGridDefaults.contentPadding(bottom = 24.dp)
            val resultsContentPadding = remember(baseContentPadding, bottomInsets, density) {
                BottomInsetPaddingValues(
                    base = baseContentPadding,
                    insets = bottomInsets,
                    density = density,
                )
            }
            NoteGrid(
                isGridMode = isGridMode,
                modifier = Modifier.testTag("home_search_results"),
                contentPadding = resultsContentPadding,
            ) {
                gridItems(
                    items = results,
                    key = { "search:${it.listKey}" },
                    contentType = { "search-result" },
                ) { result ->
                    val title = remember(result, highlight) {
                        result.titleMatch?.highlighted(highlight) ?: AnnotatedString(result.title)
                    }
                    val tags = remember(result, highlight) {
                        result.tagMatches.take(2).map { it.highlighted(highlight) }
                    }
                    val highlightedMatches = remember(result, highlight) {
                        result.matches.take(3).map { it.highlighted(highlight) }
                    }
                    NoteCard(
                        title = title,
                        isSelected = false,
                        onClick = { onNoteClick(result) },
                        onClickLabel = openLabel,
                        coverPath = result.coverPath,
                        titleMaxLines = if (result.titleMatch == null) 2 else 3,
                        tags = tags,
                        tagMaxLines = 2,
                    ) { colors ->
                        Text(
                            text = result.path.relativePath,
                            style = cardMetaStyle,
                            color = onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        if (result.section.isNotBlank()) {
                            Text(
                                text = result.section,
                                style = cardMetaStyle,
                                color = onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (highlightedMatches.isNotEmpty()) {
                            val containerColor = colors.container
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .clipToBounds()
                                    .drawWithCache {
                                        val brush = Brush.verticalGradient(
                                            0.78f to Color.Transparent,
                                            1f to containerColor,
                                        )
                                        onDrawWithContent {
                                            drawContent()
                                            drawRect(brush)
                                        }
                                    },
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                highlightedMatches.forEach { matchText ->
                                    Text(
                                        text = matchText,
                                        style = notePreviewBodyStyle,
                                        color = colors.body,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val RecentSearchItemInset = 8.dp

@Stable
private data class BottomInsetPaddingValues(
    private val base: PaddingValues,
    private val insets: WindowInsets,
    private val density: Density,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        base.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding(): Dp =
        base.calculateTopPadding()

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        base.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding(): Dp =
        base.calculateBottomPadding() + with(density) { insets.getBottom(this).toDp() }
}

private fun SearchMatch.highlighted(style: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(text)
    ranges.forEach { range ->
        addStyle(style, range.first, range.last + 1)
    }
}

@Composable
internal fun SearchDelayedContent(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = rememberDelayedVisibility(active = true),
        modifier = modifier,
        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
    ) {
        content()
    }
}

@Composable
private fun HomeSearchHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxSize()
            .padding(start = NoteGridDefaults.margin(), end = NoteGridDefaults.margin(), top = 24.dp),
    )
}

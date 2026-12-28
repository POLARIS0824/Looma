@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_select_note_label
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.model.NoteId
import com.example.looma.core.ui.notecard.FadedMarkdownPreview
import com.example.looma.core.ui.notecard.noteCardColors

@Composable
internal fun HomeRecentRow(
    items: List<NoteEntry>,
    selection: Set<NoteId>,
    listState: LazyListState,
    onNoteClick: (NoteId) -> Unit,
    onNoteLongClick: (NoteId) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val motion = MaterialTheme.motionScheme
    val selectLabel = stringResource(Res.string.home_select_note_label)
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            items = items,
            key = { "${it.id.vaultId.value}/${it.id.path.relativePath}" },
            contentType = { "recent-card" },
        ) { item ->
            HomeRecentCard(
                item = item,
                isSelected = item.id in selection,
                selectLabel = selectLabel,
                onClick = { onNoteClick(item.id) },
                onLongClick = { onNoteLongClick(item.id) },
                modifier = Modifier.animateItem(
                    fadeInSpec = motion.defaultEffectsSpec(),
                    placementSpec = motion.defaultSpatialSpec(),
                    fadeOutSpec = motion.fastEffectsSpec(),
                ),
            )
        }
    }
}

@Composable
private fun HomeRecentCard(
    item: NoteEntry,
    isSelected: Boolean,
    selectLabel: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = noteCardColors(isSelected)
    Card(
        modifier = modifier
            .width(RecentCardWidth)
            .semantics { selected = isSelected },
        shape = MaterialTheme.shapes.largeIncreased,
        colors = CardDefaults.cardColors(containerColor = colors.container, contentColor = colors.title),
        border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = RecentCardMinHeight)
                .combinedClickable(
                    onLongClickLabel = selectLabel,
                    onLongClick = onLongClick,
                    onClick = onClick,
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FadedMarkdownPreview(
                markdown = item.markdownSnippet,
                bodyColor = colors.body,
                containerColor = colors.container,
                emptyTextStyle = MaterialTheme.typography.bodySmall,
                onSelectedContainer = isSelected,
                modifier = Modifier.fillMaxWidth().height(RecentPreviewHeight),
            )
        }
    }
}

private val RecentCardWidth = 168.dp
private val RecentCardMinHeight = 152.dp
private val RecentPreviewHeight = 96.dp

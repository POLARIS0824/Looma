package com.example.looma.feature.note.ui.read

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_note
import com.example.looma.shared.resources.note_backlinks_title
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.wiki.Backlink
import com.example.looma.core.ui.components.SectionHeader

@Composable
fun BacklinksSection(
    backlinks: List<Backlink>,
    onOpen: (NoteId) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (backlinks.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(
            title = stringResource(Res.string.note_backlinks_title, backlinks.size),
            first = false,
        )
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            backlinks.forEachIndexed { index, backlink ->
                SegmentedListItem(
                    onClick = { onOpen(backlink.id) },
                    shapes = ListItemDefaults.segmentedShapes(index, backlinks.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    leadingContent = {
                        Icon(
                            painter = painterResource(Res.drawable.ic_note),
                            contentDescription = null,
                        )
                    },
                ) {
                    Text(
                        text = backlink.title,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

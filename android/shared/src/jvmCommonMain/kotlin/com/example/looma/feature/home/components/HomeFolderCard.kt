@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_folder_actions_description
import com.example.looma.shared.resources.ic_check
import com.example.looma.shared.resources.ic_folder
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.ui.notecard.noteCardColors

@Composable
internal fun HomeFolderCard(
    item: VaultFolder,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    actionsLabel: String = stringResource(Res.string.home_folder_actions_description),
) {
    val colors = noteCardColors(isSelected)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics { selected = isSelected },
        shape = MaterialTheme.shapes.largeIncreased,
        colors = CardDefaults.cardColors(containerColor = colors.container, contentColor = colors.title),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .combinedClickable(
                    onLongClickLabel = actionsLabel,
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FolderIcon(tint = colors.icon)
            FolderName(
                name = item.name,
                color = colors.title,
                maxLines = 2,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            if (isSelected) {
                SelectedCheck(tint = colors.selectedCheck)
            }
        }
    }
}

@Composable
internal fun HomeFolderGroup(
    folders: List<VaultFolder>,
    selected: FolderPath?,
    onFolderClick: (VaultFolder) -> Unit,
    onFolderLongClick: (VaultFolder) -> Unit,
    modifier: Modifier = Modifier,
    actionsLabel: String = stringResource(Res.string.home_folder_actions_description),
) {
    if (folders.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        folders.forEachIndexed { index, folder ->
            val isSelected = folder.path == selected
            val colors = noteCardColors(isSelected)
            SegmentedListItem(
                onClick = { onFolderClick(folder) },
                onLongClick = { onFolderLongClick(folder) },
                onLongClickLabel = actionsLabel,
                shapes = ListItemDefaults.segmentedShapes(index, folders.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = colors.container,
                    contentColor = colors.title,
                    leadingContentColor = colors.icon,
                    trailingContentColor = colors.title,
                ),
                modifier = Modifier.semantics { this.selected = isSelected },
                leadingContent = { FolderIcon(tint = colors.icon) },
                trailingContent = if (isSelected) {
                    { SelectedCheck(tint = colors.selectedCheck) }
                } else {
                    null
                },
            ) {
                FolderName(name = folder.name, color = colors.title, maxLines = 1)
            }
        }
    }
}

@Composable
private fun FolderIcon(tint: Color) {
    Icon(
        painter = painterResource(Res.drawable.ic_folder),
        contentDescription = null,
        tint = tint,
    )
}

@Composable
private fun SelectedCheck(tint: Color) {
    Icon(
        painter = painterResource(Res.drawable.ic_check),
        contentDescription = null,
        tint = tint,
    )
}

@Composable
private fun FolderName(
    name: String,
    color: Color,
    maxLines: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = name,
        style = MaterialTheme.typography.titleSmall,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

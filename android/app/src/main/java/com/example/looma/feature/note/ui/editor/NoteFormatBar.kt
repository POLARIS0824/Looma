@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_bold
import com.example.looma.shared.resources.editor_bullet_list
import com.example.looma.shared.resources.editor_checklist
import com.example.looma.shared.resources.editor_code_block
import com.example.looma.shared.resources.editor_divider
import com.example.looma.shared.resources.editor_h1
import com.example.looma.shared.resources.editor_h2
import com.example.looma.shared.resources.editor_h3
import com.example.looma.shared.resources.editor_highlight
import com.example.looma.shared.resources.editor_inline_code
import com.example.looma.shared.resources.editor_insert_image
import com.example.looma.shared.resources.editor_italic
import com.example.looma.shared.resources.editor_link
import com.example.looma.shared.resources.editor_numbered_list
import com.example.looma.shared.resources.editor_quote
import com.example.looma.shared.resources.editor_redo
import com.example.looma.shared.resources.editor_strikethrough
import com.example.looma.shared.resources.editor_table
import com.example.looma.shared.resources.editor_undo
import com.example.looma.shared.resources.editor_uploading_image
import com.example.looma.shared.resources.editor_wikilink
import com.example.looma.shared.resources.ic_editor_bold
import com.example.looma.shared.resources.ic_editor_bullet_list
import com.example.looma.shared.resources.ic_editor_checklist
import com.example.looma.shared.resources.ic_editor_code
import com.example.looma.shared.resources.ic_editor_code_block
import com.example.looma.shared.resources.ic_editor_divider
import com.example.looma.shared.resources.ic_editor_h1
import com.example.looma.shared.resources.ic_editor_h2
import com.example.looma.shared.resources.ic_editor_h3
import com.example.looma.shared.resources.ic_editor_highlight
import com.example.looma.shared.resources.ic_editor_image
import com.example.looma.shared.resources.ic_editor_italic
import com.example.looma.shared.resources.ic_editor_link
import com.example.looma.shared.resources.ic_editor_numbered_list
import com.example.looma.shared.resources.ic_editor_quote
import com.example.looma.shared.resources.ic_editor_redo
import com.example.looma.shared.resources.ic_editor_strikethrough
import com.example.looma.shared.resources.ic_editor_table
import com.example.looma.shared.resources.ic_editor_undo
import com.example.looma.shared.resources.ic_editor_wikilink
import com.example.looma.core.ui.components.rememberDelayedVisibility
import com.example.looma.feature.note.domain.MarkdownBlockStyle
import com.example.looma.feature.note.domain.MarkdownCommand
import com.example.looma.feature.note.domain.MarkdownFormatState
import com.example.looma.feature.note.domain.MarkdownInlineStyle
import com.example.looma.feature.note.domain.ToolbarItem

internal val NoteFormatBarHeight = 52.dp

@Composable
internal fun NoteFormatBar(
    formatState: MarkdownFormatState,
    canUndo: Boolean,
    canRedo: Boolean,
    onCommand: (MarkdownCommand) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onWikiLink: () -> Unit,
    wikiLinkOpen: Boolean = false,
    toolbarOrder: List<ToolbarItem> = ToolbarItem.DEFAULT_ORDER,
    isUploadingImage: Boolean = false,
    onInsertImage: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val availableItems = remember(toolbarOrder) { toolbarOrder.filter { it.isAvailable } }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(NoteFormatBarHeight)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            availableItems.forEach { item ->
                when (item) {
                    ToolbarItem.Undo -> HistoryButton(
                        icon = Res.drawable.ic_editor_undo,
                        label = Res.string.editor_undo,
                        enabled = canUndo,
                        onClick = onUndo,
                    )

                    ToolbarItem.Redo -> HistoryButton(
                        icon = Res.drawable.ic_editor_redo,
                        label = Res.string.editor_redo,
                        enabled = canRedo,
                        onClick = onRedo,
                    )

                    ToolbarItem.WikiLink -> ToolbarToggleButton(
                        icon = Res.drawable.ic_editor_wikilink,
                        label = stringResource(Res.string.editor_wikilink),
                        checked = wikiLinkOpen,
                        onCheckedChange = { onWikiLink() },
                    )

                    ToolbarItem.InsertImage -> if (rememberDelayedVisibility(isUploadingImage)) {
                        val uploading = stringResource(Res.string.editor_uploading_image)
                        LoadingIndicator(
                            modifier = Modifier
                                .size(48.dp)
                                .semantics { contentDescription = uploading },
                        )
                    } else {
                        ToolbarIconButton(
                            icon = Res.drawable.ic_editor_image,
                            label = stringResource(Res.string.editor_insert_image),
                            onClick = onInsertImage,
                            enabled = !isUploadingImage,
                        )
                    }

                    else -> {
                        formatActionMap[item]?.let { action ->
                            FormatButton(action, formatState, onCommand)
                        }
                    }
                }
            }
        }
    }
}

internal data class FormatAction(
    val command: MarkdownCommand,
    val label: StringResource,
    val icon: DrawableResource,
    val isToggle: Boolean = true,
    val isActive: (MarkdownFormatState) -> Boolean,
)

private val formatActionMap: Map<ToolbarItem, FormatAction> = mapOf(
    ToolbarItem.Bold to FormatAction(
        MarkdownCommand.Bold,
        Res.string.editor_bold,
        Res.drawable.ic_editor_bold,
    ) {
        MarkdownInlineStyle.Bold in it.inline
    },
    ToolbarItem.Italic to FormatAction(
        MarkdownCommand.Italic,
        Res.string.editor_italic,
        Res.drawable.ic_editor_italic,
    ) {
        MarkdownInlineStyle.Italic in it.inline
    },
    ToolbarItem.Strikethrough to FormatAction(
        MarkdownCommand.Strikethrough,
        Res.string.editor_strikethrough,
        Res.drawable.ic_editor_strikethrough,
    ) {
        MarkdownInlineStyle.Strikethrough in it.inline
    },
    ToolbarItem.Highlight to FormatAction(
        MarkdownCommand.Highlight,
        Res.string.editor_highlight,
        Res.drawable.ic_editor_highlight,
    ) {
        MarkdownInlineStyle.Highlight in it.inline
    },
    ToolbarItem.Link to FormatAction(
        MarkdownCommand.Link,
        Res.string.editor_link,
        Res.drawable.ic_editor_link,
        isToggle = false,
    ) {
        false
    },
    ToolbarItem.InlineCode to FormatAction(
        MarkdownCommand.InlineCode,
        Res.string.editor_inline_code,
        Res.drawable.ic_editor_code,
    ) {
        MarkdownInlineStyle.InlineCode in it.inline
    },
    ToolbarItem.Heading1 to FormatAction(
        MarkdownCommand.Heading1,
        Res.string.editor_h1,
        Res.drawable.ic_editor_h1,
    ) {
        it.headingLevel == 1
    },
    ToolbarItem.Heading2 to FormatAction(
        MarkdownCommand.Heading2,
        Res.string.editor_h2,
        Res.drawable.ic_editor_h2,
    ) {
        it.headingLevel == 2
    },
    ToolbarItem.Heading3 to FormatAction(
        MarkdownCommand.Heading3,
        Res.string.editor_h3,
        Res.drawable.ic_editor_h3,
    ) {
        it.headingLevel == 3
    },
    ToolbarItem.BulletList to FormatAction(
        MarkdownCommand.BulletList,
        Res.string.editor_bullet_list,
        Res.drawable.ic_editor_bullet_list,
    ) {
        it.block == MarkdownBlockStyle.BulletList
    },
    ToolbarItem.NumberedList to FormatAction(
        MarkdownCommand.NumberedList,
        Res.string.editor_numbered_list,
        Res.drawable.ic_editor_numbered_list,
    ) {
        it.block == MarkdownBlockStyle.NumberedList
    },
    ToolbarItem.Checklist to FormatAction(
        MarkdownCommand.Checklist,
        Res.string.editor_checklist,
        Res.drawable.ic_editor_checklist,
    ) {
        it.block == MarkdownBlockStyle.Checklist
    },
    ToolbarItem.Quote to FormatAction(
        MarkdownCommand.Quote,
        Res.string.editor_quote,
        Res.drawable.ic_editor_quote,
    ) {
        it.block == MarkdownBlockStyle.Quote
    },
    ToolbarItem.CodeBlock to FormatAction(
        MarkdownCommand.CodeBlock,
        Res.string.editor_code_block,
        Res.drawable.ic_editor_code_block,
        isToggle = false,
    ) {
        false
    },
    ToolbarItem.Table to FormatAction(
        MarkdownCommand.Table,
        Res.string.editor_table,
        Res.drawable.ic_editor_table,
        isToggle = false,
    ) {
        false
    },
    ToolbarItem.Divider to FormatAction(
        MarkdownCommand.Divider,
        Res.string.editor_divider,
        Res.drawable.ic_editor_divider,
        isToggle = false,
    ) {
        false
    },
)

@Composable
private fun HistoryButton(
    icon: DrawableResource,
    label: StringResource,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ToolbarIconButton(
        icon = icon,
        label = stringResource(label),
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(),
    )
}

@Composable
private fun FormatButton(
    action: FormatAction,
    formatState: MarkdownFormatState,
    onCommand: (MarkdownCommand) -> Unit,
) {
    if (action.isToggle) {
        ToolbarToggleButton(
            icon = action.icon,
            label = stringResource(action.label),
            checked = action.isActive(formatState),
            onCheckedChange = { onCommand(action.command) },
        )
    } else {
        ToolbarIconButton(
            icon = action.icon,
            label = stringResource(action.label),
            onClick = { onCommand(action.command) },
        )
    }
}

@Composable
private fun ToolbarIconButton(
    icon: DrawableResource,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ),
) {
    ToolbarButton(icon = icon, label = label) { buttonIcon ->
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(48.dp),
            enabled = enabled,
            colors = colors,
            content = buttonIcon,
        )
    }
}

@Composable
private fun ToolbarToggleButton(
    icon: DrawableResource,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ToolbarButton(icon = icon, label = label) { buttonIcon ->
        IconToggleButton(
            checked = checked,
            onCheckedChange = onCheckedChange,
            shapes = IconButtonDefaults.toggleableShapes(),
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.iconToggleButtonColors(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
            content = buttonIcon,
        )
    }
}

@Composable
private fun ToolbarButton(
    icon: DrawableResource,
    label: String,
    button: @Composable (content: @Composable () -> Unit) -> Unit,
) {
    ToolbarTooltip(label) {
        button {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ToolbarTooltip(label: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        content = content,
    )
}

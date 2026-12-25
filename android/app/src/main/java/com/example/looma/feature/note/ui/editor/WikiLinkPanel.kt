package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_cancel
import com.example.looma.shared.resources.editor_wikilink_empty
import com.example.looma.shared.resources.editor_wikilink_search
import com.example.looma.shared.resources.ic_close
import com.example.looma.shared.resources.ic_search
import com.example.looma.core.model.wiki.WikiNote
import com.example.looma.core.ui.input.isRepeatKeyEvent
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.note.domain.WikiLinkMatcher

@Composable
internal fun WikiLinkPanel(
    candidates: List<WikiNote>,
    onPick: (WikiNote) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val query = rememberTextFieldState()
    val focusRequester = remember { FocusRequester() }
    val queryText = query.text.toString()
    val matches = remember(queryText, candidates) { WikiLinkMatcher.filterCandidates(candidates, queryText) }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = LoomaTokens.colors.sheet,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(Res.drawable.ic_search),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                BasicTextField(
                    state = query,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            when (event.key) {
                                Key.Enter, Key.NumPadEnter -> {
                                    if (event.type == KeyEventType.KeyDown && !event.isRepeatKeyEvent) {
                                        matches.firstOrNull()?.let(onPick)
                                    }
                                    true
                                }
                                Key.Escape -> {
                                    if (event.type == KeyEventType.KeyDown) onDismiss()
                                    true
                                }
                                else -> false
                            }
                        },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onKeyboardAction = { matches.firstOrNull()?.let(onPick) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorator = { inner ->
                        Box {
                            if (query.text.isEmpty()) {
                                Text(
                                    text = stringResource(Res.string.editor_wikilink_search),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        }
                    },
                )
                IconButton(onClick = onDismiss, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_close),
                        contentDescription = stringResource(Res.string.editor_cancel),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (matches.isEmpty()) {
                Text(
                    text = stringResource(Res.string.editor_wikilink_empty),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                    style = LoomaTokens.type.cardMeta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val cardColor = LoomaTokens.colors.card
                val cardMetaStyle = LoomaTokens.type.cardMeta
                val colorScheme = MaterialTheme.colorScheme
                val typography = MaterialTheme.typography
                val itemColors = ListItemDefaults.segmentedColors(containerColor = cardColor)
                LazyColumn(
                    modifier = Modifier
                        .heightIn(max = 216.dp)
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    itemsIndexed(
                        items = matches,
                        key = { _, it -> it.id.path.relativePath },
                        contentType = { _, it ->
                            if (it.id.path.relativePath.substringBeforeLast('/', "").isNotEmpty()) {
                                "wiki-with-folder"
                            } else {
                                "wiki-root"
                            }
                        },
                    ) { index, note ->
                        val folder = note.id.path.relativePath.substringBeforeLast('/', "")
                        SegmentedListItem(
                            onClick = { onPick(note) },
                            shapes = ListItemDefaults.segmentedShapes(index, matches.size),
                            colors = itemColors,
                            supportingContent = if (folder.isNotEmpty()) {
                                {
                                    Text(
                                        text = folder,
                                        style = cardMetaStyle,
                                        color = colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else {
                                null
                            },
                        ) {
                            Text(
                                text = note.title,
                                style = typography.titleMedium,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

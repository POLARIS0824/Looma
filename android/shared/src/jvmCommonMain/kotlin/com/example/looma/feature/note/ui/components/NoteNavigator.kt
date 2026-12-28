package com.example.looma.feature.note.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.TextRange
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.dialog_cancel
import com.example.looma.shared.resources.ic_note_navigate
import com.example.looma.shared.resources.note_find
import com.example.looma.shared.resources.note_locate
import com.example.looma.shared.resources.note_navigate
import com.example.looma.shared.resources.note_next
import com.example.looma.shared.resources.note_no_headings
import com.example.looma.shared.resources.note_no_matches
import com.example.looma.shared.resources.note_previous
import com.example.looma.core.ui.components.DelayedLoadingIndicator
import com.example.looma.core.markdown.MarkdownOutline
import com.example.looma.core.markdown.OutlineHeading
import com.example.looma.core.ui.markdown.PreparedMarkdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 顶栏中的文档内导航/查找弹窗按钮
 */
@Composable
internal fun NoteNavigator(
    snapshot: () -> String,
    prepared: PreparedMarkdown.Ready?,
    jump: (String, TextRange) -> Unit,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    val field = rememberTextFieldState()
    var lastOffset by rememberSaveable { mutableIntStateOf(0) }
    IconButton(onClick = { visible = true }, shapes = IconButtonDefaults.shapes()) {
        Icon(
            painter = painterResource(Res.drawable.ic_note_navigate),
            contentDescription = stringResource(Res.string.note_navigate),
        )
    }
    if (!visible) return
    val source = snapshot()
    val query = field.text.toString()
    var start by remember(query, source) { mutableIntStateOf(if (query.isEmpty()) 0 else lastOffset) }
    var backwards by remember(query) { mutableStateOf(false) }
    val latestPrepared by rememberUpdatedState(prepared)
    val outline by produceState<List<OutlineHeading>?>(initialValue = null, key1 = source) {
        value = null
        value = withContext(Dispatchers.Default) {
            val ready = latestPrepared?.takeIf { it.source == source }
            MarkdownOutline.headings(source, ready?.index?.bodyStart, ready?.state?.node)
        }
    }
    val match = if (query.isEmpty()) {
        null
    } else {
        produceState<Int?>(initialValue = null, source, query, start, backwards) {
            value = null
            value = withContext(Dispatchers.Default) {
                if (backwards) {
                    source.lastIndexOf(query, start, true).takeIf { it >= 0 } ?: source.lastIndexOf(query, ignoreCase = true)
                } else {
                    source.indexOf(query, start, true).takeIf { it >= 0 } ?: source.indexOf(query, ignoreCase = true)
                }
            }
        }.value
    }
    fun go(range: TextRange) {
        lastOffset = range.min
        jump(source, range)
        visible = false
    }
    val at = match
    AlertDialog(
        onDismissRequest = { visible = false },
        title = { Text(stringResource(Res.string.note_navigate)) },
        text = {
            Column {
                OutlinedTextField(
                    state = field,
                    label = { Text(stringResource(Res.string.note_find)) },
                    labelPosition = TextFieldLabelPosition.Inside(),
                    shape = OutlinedTextFieldDefaults.roundedShape,
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
                if (query.isEmpty()) {
                    val headings = outline
                    when {
                        headings == null -> DelayedLoadingIndicator(true)
                        headings.isEmpty() -> Text(stringResource(Res.string.note_no_headings))
                        else -> LazyColumn(Modifier.weight(1f, fill = false)) {
                            items(headings, key = { it.start }, contentType = { "heading" }) { heading ->
                                TextButton(onClick = { go(TextRange(heading.start)) }, shapes = ButtonDefaults.shapes()) {
                                    Text("H" + heading.level + "  " + heading.title)
                                }
                            }
                        }
                    }
                } else if (at == null) {
                    DelayedLoadingIndicator(true)
                } else if (at < 0) {
                    Text(stringResource(Res.string.note_no_matches))
                } else {
                    Text(
                        source.substring(
                            (at - 45).coerceAtLeast(0),
                            (at + query.length + 75).coerceAtMost(source.length),
                        ),
                    )
                    Row {
                        TextButton(
                            onClick = {
                                backwards = true
                                start = at - 1
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(stringResource(Res.string.note_previous))
                        }
                        TextButton(
                            onClick = {
                                backwards = false
                                start = at + query.length
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(stringResource(Res.string.note_next))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (query.isNotEmpty() && at != null && at >= 0) {
                TextButton(
                    onClick = { go(TextRange(at, at + query.length)) },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(Res.string.note_locate))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { visible = false }, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.dialog_cancel))
            }
        },
    )
}

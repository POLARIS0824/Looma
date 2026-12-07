package com.example.looma.feature.note.ui.components

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.example.looma.R
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.note.ui.NoteMode

@Composable
internal fun NoteTopBar(
    mode: NoteMode,
    onNavigateUp: () -> Unit,
    onToggleMode: (() -> Unit)?,
    modifier: Modifier = Modifier,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable () -> Unit = {},
    title: @Composable () -> Unit = {},
) {
    TopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = {
            IconButton(
                onClick = onNavigateUp,
                modifier = Modifier.testTag("note_back_button"),
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.editor_back),
                )
            }
        },
        actions = {
            actions()
            val toggle = onToggleMode
            if (toggle != null) {
                IconButton(
                    onClick = toggle,
                    modifier = Modifier.testTag("note_toggle_mode_button"),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(
                            if (mode == NoteMode.Read) {
                                R.drawable.ic_editor_edit
                            } else {
                                R.drawable.ic_editor_preview
                            },
                        ),
                        contentDescription = stringResource(
                            if (mode == NoteMode.Read) R.string.note_edit else R.string.note_read,
                        ),
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = LoomaTokens.colors.noteCanvas,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        scrollBehavior = scrollBehavior,
    )
}

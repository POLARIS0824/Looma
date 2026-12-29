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
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_back
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_editor_edit
import com.example.looma.shared.resources.ic_editor_preview
import com.example.looma.shared.resources.note_edit
import com.example.looma.shared.resources.note_read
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
                    painter = painterResource(Res.drawable.ic_arrow_back),
                    contentDescription = stringResource(Res.string.editor_back),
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
                                Res.drawable.ic_editor_edit
                            } else {
                                Res.drawable.ic_editor_preview
                            },
                        ),
                        contentDescription = stringResource(
                            if (mode == NoteMode.Read) Res.string.note_edit else Res.string.note_read,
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

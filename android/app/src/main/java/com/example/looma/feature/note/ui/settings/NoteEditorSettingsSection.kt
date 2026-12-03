package com.example.looma.feature.note.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.R
import com.example.looma.core.ui.components.SettingsGroup
import com.example.looma.core.ui.components.SettingsRow
import com.example.looma.core.ui.components.SettingsSwitchRow

@Composable
fun NoteEditorSettingsSection(
    viewModel: NoteEditorSettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showToolbarSheet by rememberSaveable { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxWidth()) {
        SettingsGroup(title = stringResource(R.string.settings_section_notes)) {
            SettingsSwitchRow(
                index = 0,
                count = 3,
                title = stringResource(R.string.settings_show_inline_title),
                description = stringResource(R.string.settings_show_inline_title_desc),
                checked = state.showInlineTitle,
                enabled = true,
                onCheckedChange = viewModel::setShowInlineTitle,
            )
            SettingsSwitchRow(
                index = 1,
                count = 3,
                title = stringResource(R.string.settings_keep_empty_notes),
                description = stringResource(R.string.settings_keep_empty_notes_desc),
                checked = state.keepEmptyNotes,
                enabled = true,
                onCheckedChange = viewModel::setKeepEmptyNotes,
            )
            SettingsRow(
                index = 2,
                count = 3,
                title = stringResource(R.string.settings_toolbar_order),
                description = stringResource(R.string.settings_toolbar_order_desc),
                trailing = {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                    )
                },
                onClick = { showToolbarSheet = true },
            )
        }
    }

    if (showToolbarSheet) {
        ToolbarOrderSheet(
            current = state.toolbarOrder,
            onSave = { order ->
                viewModel.setToolbarOrder(order)
                showToolbarSheet = false
            },
            onDismiss = { showToolbarSheet = false },
        )
    }
}

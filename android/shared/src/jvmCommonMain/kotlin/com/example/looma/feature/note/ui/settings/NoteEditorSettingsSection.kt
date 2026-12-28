package com.example.looma.feature.note.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_chevron_right
import com.example.looma.shared.resources.settings_keep_empty_notes
import com.example.looma.shared.resources.settings_keep_empty_notes_desc
import com.example.looma.shared.resources.settings_section_notes
import com.example.looma.shared.resources.settings_show_inline_title
import com.example.looma.shared.resources.settings_show_inline_title_desc
import com.example.looma.shared.resources.settings_toolbar_order
import com.example.looma.shared.resources.settings_toolbar_order_desc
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

    SettingsGroup(
        title = stringResource(Res.string.settings_section_notes),
        modifier = modifier.fillMaxWidth(),
    ) {
        SettingsSwitchRow(
            index = 0,
            count = 3,
            title = stringResource(Res.string.settings_show_inline_title),
            description = stringResource(Res.string.settings_show_inline_title_desc),
            checked = state.showInlineTitle,
            enabled = true,
            onCheckedChange = viewModel::setShowInlineTitle,
        )
        SettingsSwitchRow(
            index = 1,
            count = 3,
            title = stringResource(Res.string.settings_keep_empty_notes),
            description = stringResource(Res.string.settings_keep_empty_notes_desc),
            checked = state.keepEmptyNotes,
            enabled = true,
            onCheckedChange = viewModel::setKeepEmptyNotes,
        )
        SettingsRow(
            index = 2,
            count = 3,
            title = stringResource(Res.string.settings_toolbar_order),
            description = stringResource(Res.string.settings_toolbar_order_desc),
            trailing = {
                Icon(
                    painter = painterResource(Res.drawable.ic_chevron_right),
                    contentDescription = null,
                )
            },
            onClick = { showToolbarSheet = true },
        )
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

package com.example.looma.feature.imagebed.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.dialog_cancel
import com.example.looma.shared.resources.dialog_save
import com.example.looma.shared.resources.settings_image_link_custom_hint
import com.example.looma.shared.resources.settings_image_link_custom_template
import com.example.looma.shared.resources.settings_image_link_format_custom
import com.example.looma.shared.resources.settings_image_link_format_dialog_title
import com.example.looma.shared.resources.settings_image_link_format_html
import com.example.looma.shared.resources.settings_image_link_format_markdown
import com.example.looma.shared.resources.settings_image_link_format_plain
import com.example.looma.shared.resources.settings_image_naming_preset_date_hash
import com.example.looma.shared.resources.settings_image_naming_preset_date_name
import com.example.looma.shared.resources.settings_image_naming_preset_hash
import com.example.looma.shared.resources.settings_image_naming_preset_note_folder
import com.example.looma.shared.resources.settings_image_naming_preset_timestamp_name
import com.example.looma.shared.resources.settings_image_naming_presets
import com.example.looma.shared.resources.settings_image_naming_preview
import com.example.looma.shared.resources.settings_image_naming_sheet_title
import com.example.looma.shared.resources.settings_image_naming_template_label
import com.example.looma.shared.resources.settings_image_naming_variables
import com.example.looma.shared.resources.settings_image_url_suffix
import com.example.looma.shared.resources.settings_image_url_suffix_hint
import com.example.looma.core.ui.components.rememberExpandedSheetState
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.imagebed.domain.ImageLinkFormat
import com.example.looma.feature.imagebed.domain.ImageNaming

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImageNamingSheet(
    currentTemplate: String,
    pathPrefix: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val templateState = rememberTextFieldState(currentTemplate)
    val sheetState = rememberExpandedSheetState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LoomaTokens.colors.sheet,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(Res.string.settings_image_naming_sheet_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(Res.string.settings_image_naming_presets),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ImageNamingPresetRow(templateState = templateState)
            OutlinedTextField(
                state = templateState,
                label = { Text(stringResource(Res.string.settings_image_naming_template_label)) },
                labelPosition = TextFieldLabelPosition.Inside(),
                shape = OutlinedTextFieldDefaults.roundedShape,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            ImageNamingPreviewText(
                templateState = templateState,
                pathPrefix = pathPrefix,
            )
            Text(
                text = stringResource(Res.string.settings_image_naming_variables),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ImageNaming.VARIABLES.forEach { variable ->
                    AssistChip(
                        onClick = {
                            templateState.setTextAndPlaceCursorAtEnd(templateState.text.toString() + variable)
                        },
                        label = { Text(variable) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.dialog_cancel))
                }
                Button(
                    onClick = { onSave(templateState.text.toString()) },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(Res.string.dialog_save))
                }
            }
        }
    }
}

@Composable
private fun ImageNamingPresetRow(templateState: TextFieldState) {
    val templateText = templateState.text.toString()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ImageNaming.PRESETS.forEach { preset ->
            val selected = templateText == preset.template
            FilterChip(
                selected = selected,
                onClick = { templateState.setTextAndPlaceCursorAtEnd(preset.template) },
                label = { Text(namingPresetLabel(preset.id)) },
            )
        }
    }
}

@Composable
private fun ImageNamingPreviewText(
    templateState: TextFieldState,
    pathPrefix: String,
) {
    val templateText = templateState.text.toString()
    val preview = remember(templateText, pathPrefix) {
        ImageNaming.preview(templateText, pathPrefix)
    }
    Text(
        text = stringResource(Res.string.settings_image_naming_preview, preview),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun LinkFormatDialog(
    currentFormat: ImageLinkFormat,
    currentCustomTemplate: String,
    onSave: (ImageLinkFormat, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember { mutableStateOf(currentFormat) }
    val customState = rememberTextFieldState(currentCustomTemplate)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.settings_image_link_format_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ImageLinkFormat.entries.forEach { format ->
                        val optionSelected = format == selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .selectable(
                                    selected = optionSelected,
                                    onClick = { selected = format },
                                    role = Role.RadioButton,
                                )
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = optionSelected, onClick = null)
                            Text(
                                text = linkFormatLabel(format),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                if (selected == ImageLinkFormat.Custom) {
                    OutlinedTextField(
                        state = customState,
                        label = { Text(stringResource(Res.string.settings_image_link_custom_template)) },
                        labelPosition = TextFieldLabelPosition.Inside(),
                        shape = OutlinedTextFieldDefaults.roundedShape,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        supportingText = { Text(stringResource(Res.string.settings_image_link_custom_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(selected, customState.text.toString()) },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.dialog_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.dialog_cancel))
            }
        },
    )
}

@Composable
internal fun UrlSuffixDialog(
    currentSuffix: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val suffixState = rememberTextFieldState(currentSuffix)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.settings_image_url_suffix)) },
        text = {
            OutlinedTextField(
                state = suffixState,
                label = { Text(stringResource(Res.string.settings_image_url_suffix)) },
                labelPosition = TextFieldLabelPosition.Inside(),
                shape = OutlinedTextFieldDefaults.roundedShape,
                lineLimits = TextFieldLineLimits.SingleLine,
                supportingText = { Text(stringResource(Res.string.settings_image_url_suffix_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(suffixState.text.toString()) },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.dialog_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.dialog_cancel))
            }
        },
    )
}

@Composable
private fun namingPresetLabel(id: String): String = when (id) {
    "hash" -> stringResource(Res.string.settings_image_naming_preset_hash)
    "date-hash" -> stringResource(Res.string.settings_image_naming_preset_date_hash)
    "date-name" -> stringResource(Res.string.settings_image_naming_preset_date_name)
    "timestamp-name" -> stringResource(Res.string.settings_image_naming_preset_timestamp_name)
    "note-folder" -> stringResource(Res.string.settings_image_naming_preset_note_folder)
    else -> id
}

@Composable
internal fun linkFormatLabel(format: ImageLinkFormat): String = stringResource(
    when (format) {
        ImageLinkFormat.Markdown -> Res.string.settings_image_link_format_markdown
        ImageLinkFormat.Html -> Res.string.settings_image_link_format_html
        ImageLinkFormat.PlainUrl -> Res.string.settings_image_link_format_plain
        ImageLinkFormat.Custom -> Res.string.settings_image_link_format_custom
    },
)

package com.example.looma.feature.agent.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.agent_filename
import com.example.looma.shared.resources.agent_save_note
import com.example.looma.shared.resources.dialog_cancel

@Composable
internal fun AgentSaveDialog(
    answer: String,
    defaultTitle: String,
    busy: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val title = rememberTextFieldState(initialText = defaultTitle)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(Res.string.agent_save_note)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    state = title,
                    label = { Text(stringResource(Res.string.agent_filename)) },
                    labelPosition = TextFieldLabelPosition.Inside(),
                    shape = OutlinedTextFieldDefaults.roundedShape,
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
                Text(answer, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.text.isNotBlank() && !busy,
                shapes = ButtonDefaults.shapes(),
                onClick = { onSave(title.text.toString()) },
            ) {
                Text(stringResource(Res.string.agent_save_note))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !busy,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.dialog_cancel))
            }
        },
    )
}

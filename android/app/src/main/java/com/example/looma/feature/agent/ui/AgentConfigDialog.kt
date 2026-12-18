package com.example.looma.feature.agent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.looma.R
import com.example.looma.core.ui.components.ErrorBanner
import com.example.looma.core.ui.components.rememberExpandedSheetState
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.agent.domain.AgentConfigError
import com.example.looma.feature.agent.domain.AgentConfigSummary
import com.example.looma.feature.agent.domain.AgentTestPhase
import com.example.looma.feature.agent.domain.AgentTestStatus
import com.example.looma.feature.agent.ui.components.SwapIcon
import com.example.looma.feature.agent.ui.components.agentFailureText
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentConfigDialog(
    config: AgentConfigSummary,
    saving: Boolean,
    configError: AgentConfigError?,
    test: AgentTestStatus,
    onTest: (baseUrl: String, model: String, apiKey: String) -> Unit,
    onResetTest: () -> Unit,
    onSave: (baseUrl: String, model: String, apiKey: String) -> Unit,
    onForget: () -> Unit,
    onDismiss: () -> Unit,
) {
    val baseUrl = rememberTextFieldState(config.baseUrl)
    val model = rememberTextFieldState(config.model)
    val apiKey = rememberTextFieldState("")
    val busy = saving || test.phase == AgentTestPhase.TESTING
    val draft = {
        Triple(baseUrl.text.toString(), model.text.toString(), apiKey.text.toString())
    }
    val currentReset by rememberUpdatedState(onResetTest)
    val sheetState = rememberExpandedSheetState()

    LaunchedEffect(Unit) {
        snapshotFlow(draft)
            .distinctUntilChanged()
            .drop(1)
            .collect { currentReset() }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheetState,
        containerColor = LoomaTokens.colors.sheet,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(start = 8.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            ) {
                IconButton(
                    onClick = onDismiss,
                    enabled = !saving,
                    modifier = Modifier.align(Alignment.CenterStart),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    SwapIcon(
                        iconRes = R.drawable.ic_close,
                        contentDescription = stringResource(android.R.string.cancel),
                    )
                }
                Text(
                    text = stringResource(R.string.agent_config_title),
                    modifier = Modifier.align(Alignment.Center).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.agent_config_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (config.apiKeyUnavailable) {
                    ErrorBanner(message = stringResource(R.string.agent_config_key_unavailable))
                }
                OutlinedTextField(
                    state = baseUrl,
                    enabled = !busy,
                    label = { Text(stringResource(R.string.agent_config_base_url)) },
                    supportingText = { Text(stringResource(R.string.agent_config_base_url_hint)) },
                    labelPosition = TextFieldLabelPosition.Inside(),
                    shape = OutlinedTextFieldDefaults.roundedShape,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    state = model,
                    enabled = !busy,
                    label = { Text(stringResource(R.string.agent_config_model)) },
                    supportingText = { Text(stringResource(R.string.agent_config_model_hint)) },
                    labelPosition = TextFieldLabelPosition.Inside(),
                    shape = OutlinedTextFieldDefaults.roundedShape,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedSecureTextField(
                    state = apiKey,
                    enabled = !busy,
                    label = { Text(stringResource(R.string.agent_config_api_key)) },
                    labelPosition = TextFieldLabelPosition.Inside(),
                    shape = OutlinedTextFieldDefaults.roundedShape,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(
                        if (config.hasApiKey) {
                            R.string.agent_config_api_key_saved
                        } else {
                            R.string.agent_config_api_key_new
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.agent_config_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                configError?.let { error ->
                    ErrorBanner(message = agentConfigErrorText(error))
                }
                AgentConnectionStatus(test = test)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = {
                            val values = draft()
                            onTest(values.first, values.second, values.third)
                        },
                        enabled = !busy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.agent_test_connection))
                    }
                    if (config.baseUrl.isNotBlank() || config.hasApiKey) {
                        TextButton(
                            onClick = onForget,
                            enabled = !busy,
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(stringResource(R.string.agent_forget))
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !saving,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.dialog_cancel))
                    }
                    Button(
                        onClick = {
                            val values = draft()
                            onSave(values.first, values.second, values.third)
                        },
                        enabled = !busy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.dialog_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentConnectionStatus(test: AgentTestStatus) {
    when (test.phase) {
        AgentTestPhase.IDLE -> Unit
        AgentTestPhase.TESTING -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = stringResource(R.string.agent_test_testing),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AgentTestPhase.SUCCEEDED -> Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.agent_test_success),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        AgentTestPhase.FAILED -> ErrorBanner(
            message = agentFailureText(test.failure ?: return),
        )
    }
}

@Composable
internal fun agentConfigErrorText(error: AgentConfigError): String = stringResource(
    when (error) {
        AgentConfigError.BASE_URL_REQUIRED -> R.string.agent_config_error_base_url_required
        AgentConfigError.BASE_URL_HTTPS_REQUIRED -> R.string.agent_config_error_https
        AgentConfigError.BASE_URL_INVALID -> R.string.agent_config_error_invalid_url
        AgentConfigError.BASE_URL_HAS_ENDPOINT -> R.string.agent_config_error_has_endpoint
        AgentConfigError.MODEL_REQUIRED -> R.string.agent_config_error_model_required
        AgentConfigError.MODEL_INVALID -> R.string.agent_config_error_model_invalid
        AgentConfigError.API_KEY_REQUIRED -> R.string.agent_config_error_api_key_required
        AgentConfigError.API_KEY_TOO_LONG -> R.string.agent_config_error_api_key_too_long
        AgentConfigError.STORAGE_ERROR -> R.string.agent_config_error_storage
    },
)

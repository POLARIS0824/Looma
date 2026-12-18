package com.example.looma.feature.agent.ui.providers

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.looma.R
import com.example.looma.feature.agent.domain.AgentConfigError
import com.example.looma.feature.agent.domain.ConnectionStatus
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol

@StringRes
internal fun ProviderPreset.labelRes(): Int = when (this) {
    ProviderPreset.OPENAI -> R.string.provider_preset_openai
    ProviderPreset.ANTHROPIC -> R.string.provider_preset_anthropic
    ProviderPreset.GEMINI -> R.string.provider_preset_gemini
    ProviderPreset.DEEPSEEK -> R.string.provider_preset_deepseek
    ProviderPreset.OPENROUTER -> R.string.provider_preset_openrouter
    ProviderPreset.OPENCODE_GO -> R.string.provider_preset_opencode_go
    ProviderPreset.CUSTOM -> R.string.provider_preset_custom
}

@StringRes
internal fun ProviderProtocol.labelRes(): Int = when (this) {
    ProviderProtocol.OPENAI_CHAT -> R.string.provider_protocol_openai
    ProviderProtocol.ANTHROPIC_MESSAGES -> R.string.provider_protocol_anthropic
    ProviderProtocol.GEMINI_CONTENT -> R.string.provider_protocol_gemini
}

@StringRes
internal fun ConnectionStatus.labelRes(): Int = when (this) {
    ConnectionStatus.UNCHECKED -> R.string.provider_status_unchecked
    ConnectionStatus.CHECKING -> R.string.provider_status_checking
    ConnectionStatus.OK -> R.string.provider_status_ok
    ConnectionStatus.FAILED -> R.string.provider_status_failed
}

@StringRes
internal fun ConnectionStatus.statusTextRes(): Int = when (this) {
    ConnectionStatus.UNCHECKED -> R.string.provider_edit_status_unchecked
    ConnectionStatus.CHECKING -> R.string.provider_edit_status_checking
    ConnectionStatus.OK -> R.string.provider_edit_status_ok
    ConnectionStatus.FAILED -> R.string.provider_edit_status_failed
}

@Composable
internal fun providerConfigErrorText(error: AgentConfigError): String = stringResource(
    when (error) {
        AgentConfigError.BASE_URL_REQUIRED -> R.string.provider_error_base_url_required
        AgentConfigError.BASE_URL_HTTPS_REQUIRED -> R.string.provider_error_https
        AgentConfigError.BASE_URL_INVALID -> R.string.provider_error_invalid_url
        AgentConfigError.BASE_URL_HAS_ENDPOINT -> R.string.provider_error_has_endpoint
        AgentConfigError.NAME_REQUIRED -> R.string.provider_error_name_required
        AgentConfigError.NAME_INVALID -> R.string.provider_error_name_invalid
        AgentConfigError.MODEL_REQUIRED -> R.string.provider_error_model_required
        AgentConfigError.MODEL_INVALID -> R.string.provider_error_model_invalid
        AgentConfigError.API_KEY_TOO_LONG -> R.string.provider_error_api_key_too_long
        AgentConfigError.STORAGE_ERROR -> R.string.provider_error_storage
    },
)

@Composable
internal fun ProviderTopBar(
    title: String,
    onNavigateUp: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onNavigateUp, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.nav_back),
                )
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

@Composable
internal fun ConnectionStatusBadge(status: ConnectionStatus) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (status) {
        ConnectionStatus.OK -> colors.primaryContainer to colors.onPrimaryContainer
        ConnectionStatus.FAILED -> colors.errorContainer to colors.onErrorContainer
        ConnectionStatus.UNCHECKED, ConnectionStatus.CHECKING ->
            colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    Badge(text = stringResource(status.labelRes()), container = container, content = content)
}

@Composable
internal fun Badge(text: String, container: Color, content: Color) {
    Surface(color = container, contentColor = content, shape = CircleShape) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun ProviderTextField(
    state: TextFieldState,
    label: String,
    placeholder: String? = null,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        state = state,
        label = { Text(label) },
        labelPosition = TextFieldLabelPosition.Inside(),
        shape = OutlinedTextFieldDefaults.roundedShape,
        lineLimits = TextFieldLineLimits.SingleLine,
        enabled = enabled,
        placeholder = placeholder?.takeIf { it.isNotEmpty() }?.let { text -> { Text(text) } },
        modifier = Modifier.fillMaxWidth(),
    )
}

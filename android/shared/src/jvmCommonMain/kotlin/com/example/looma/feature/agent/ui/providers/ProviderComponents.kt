package com.example.looma.feature.agent.ui.providers

import org.jetbrains.compose.resources.StringResource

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
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.nav_back
import com.example.looma.shared.resources.provider_edit_status_checking
import com.example.looma.shared.resources.provider_edit_status_failed
import com.example.looma.shared.resources.provider_edit_status_ok
import com.example.looma.shared.resources.provider_edit_status_unchecked
import com.example.looma.shared.resources.provider_error_api_key_too_long
import com.example.looma.shared.resources.provider_error_base_url_required
import com.example.looma.shared.resources.provider_error_has_endpoint
import com.example.looma.shared.resources.provider_error_https
import com.example.looma.shared.resources.provider_error_invalid_url
import com.example.looma.shared.resources.provider_error_model_invalid
import com.example.looma.shared.resources.provider_error_model_required
import com.example.looma.shared.resources.provider_error_name_invalid
import com.example.looma.shared.resources.provider_error_name_required
import com.example.looma.shared.resources.provider_error_storage
import com.example.looma.shared.resources.provider_preset_anthropic
import com.example.looma.shared.resources.provider_preset_custom
import com.example.looma.shared.resources.provider_preset_deepseek
import com.example.looma.shared.resources.provider_preset_gemini
import com.example.looma.shared.resources.provider_preset_openai
import com.example.looma.shared.resources.provider_preset_opencode_go
import com.example.looma.shared.resources.provider_preset_openrouter
import com.example.looma.shared.resources.provider_protocol_anthropic
import com.example.looma.shared.resources.provider_protocol_gemini
import com.example.looma.shared.resources.provider_protocol_openai
import com.example.looma.shared.resources.provider_status_checking
import com.example.looma.shared.resources.provider_status_failed
import com.example.looma.shared.resources.provider_status_ok
import com.example.looma.shared.resources.provider_status_unchecked
import com.example.looma.feature.agent.domain.AgentConfigError
import com.example.looma.feature.agent.domain.ConnectionStatus
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol

internal fun ProviderPreset.labelRes(): StringResource = when (this) {
    ProviderPreset.OPENAI -> Res.string.provider_preset_openai
    ProviderPreset.ANTHROPIC -> Res.string.provider_preset_anthropic
    ProviderPreset.GEMINI -> Res.string.provider_preset_gemini
    ProviderPreset.DEEPSEEK -> Res.string.provider_preset_deepseek
    ProviderPreset.OPENROUTER -> Res.string.provider_preset_openrouter
    ProviderPreset.OPENCODE_GO -> Res.string.provider_preset_opencode_go
    ProviderPreset.CUSTOM -> Res.string.provider_preset_custom
}

internal fun ProviderProtocol.labelRes(): StringResource = when (this) {
    ProviderProtocol.OPENAI_CHAT -> Res.string.provider_protocol_openai
    ProviderProtocol.ANTHROPIC_MESSAGES -> Res.string.provider_protocol_anthropic
    ProviderProtocol.GEMINI_CONTENT -> Res.string.provider_protocol_gemini
}

internal fun ConnectionStatus.labelRes(): StringResource = when (this) {
    ConnectionStatus.UNCHECKED -> Res.string.provider_status_unchecked
    ConnectionStatus.CHECKING -> Res.string.provider_status_checking
    ConnectionStatus.OK -> Res.string.provider_status_ok
    ConnectionStatus.FAILED -> Res.string.provider_status_failed
}

internal fun ConnectionStatus.statusTextRes(): StringResource = when (this) {
    ConnectionStatus.UNCHECKED -> Res.string.provider_edit_status_unchecked
    ConnectionStatus.CHECKING -> Res.string.provider_edit_status_checking
    ConnectionStatus.OK -> Res.string.provider_edit_status_ok
    ConnectionStatus.FAILED -> Res.string.provider_edit_status_failed
}

@Composable
internal fun providerConfigErrorText(error: AgentConfigError): String = stringResource(
    when (error) {
        AgentConfigError.BASE_URL_REQUIRED -> Res.string.provider_error_base_url_required
        AgentConfigError.BASE_URL_HTTPS_REQUIRED -> Res.string.provider_error_https
        AgentConfigError.BASE_URL_INVALID -> Res.string.provider_error_invalid_url
        AgentConfigError.BASE_URL_HAS_ENDPOINT -> Res.string.provider_error_has_endpoint
        AgentConfigError.NAME_REQUIRED -> Res.string.provider_error_name_required
        AgentConfigError.NAME_INVALID -> Res.string.provider_error_name_invalid
        AgentConfigError.MODEL_REQUIRED -> Res.string.provider_error_model_required
        AgentConfigError.MODEL_INVALID -> Res.string.provider_error_model_invalid
        AgentConfigError.API_KEY_TOO_LONG -> Res.string.provider_error_api_key_too_long
        AgentConfigError.STORAGE_ERROR -> Res.string.provider_error_storage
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
                    painter = painterResource(Res.drawable.ic_arrow_back),
                    contentDescription = stringResource(Res.string.nav_back),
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

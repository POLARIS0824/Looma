package com.example.looma.core.ui.s3

import org.jetbrains.compose.resources.StringResource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_cloud_done
import com.example.looma.shared.resources.ic_warning
import com.example.looma.shared.resources.settings_sync_err_auth
import com.example.looma.shared.resources.settings_sync_err_bucket_not_found
import com.example.looma.shared.resources.settings_sync_err_clock_skew
import com.example.looma.shared.resources.settings_sync_err_generic
import com.example.looma.shared.resources.settings_sync_err_invalid_config
import com.example.looma.shared.resources.settings_sync_err_network
import com.example.looma.shared.resources.settings_sync_test
import com.example.looma.shared.resources.settings_sync_test_ok
import com.example.looma.shared.resources.settings_sync_testing
import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.core.ui.components.DelayedLoadingIndicator

sealed interface S3ConnectionTestState {
    data object Idle : S3ConnectionTestState
    data object Testing : S3ConnectionTestState
    data object Succeeded : S3ConnectionTestState
    data class Failed(val messageRes: StringResource, val detail: String? = null) : S3ConnectionTestState
}

@Composable
fun S3ConfigTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: String? = null,
) {
    OutlinedTextField(
        state = state,
        label = { Text(label) },
        labelPosition = TextFieldLabelPosition.Inside(),
        shape = OutlinedTextFieldDefaults.roundedShape,
        lineLimits = TextFieldLineLimits.SingleLine,
        isError = isError,
        supportingText = supportingText?.let { text -> { Text(text) } },
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun S3TestConnectionRow(
    testState: S3ConnectionTestState,
    enabled: Boolean,
    onTestClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(
            onClick = onTestClick,
            enabled = enabled,
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(stringResource(Res.string.settings_sync_test))
        }
        S3TestFeedback(testState = testState)
    }
}

@Composable
fun S3TestFeedback(
    testState: S3ConnectionTestState,
    modifier: Modifier = Modifier,
) {
    when (testState) {
        S3ConnectionTestState.Idle -> Unit
        S3ConnectionTestState.Testing -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DelayedLoadingIndicator(loading = true, size = 24.dp)
                Text(
                    text = stringResource(Res.string.settings_sync_testing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        S3ConnectionTestState.Succeeded -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_cloud_done),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(Res.string.settings_sync_test_ok),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        is S3ConnectionTestState.Failed -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_warning),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = s3FailureMessage(testState.messageRes, testState.detail),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun s3FailureMessage(messageRes: StringResource, detail: String?): String {
    val base = stringResource(messageRes)
    return if (detail.isNullOrBlank()) base else "$base ($detail)"
}

fun s3ErrorMessageRes(error: Throwable): StringResource = when (error) {
    is S3Exception -> when (error.kind) {
        S3ErrorKind.InvalidConfig -> Res.string.settings_sync_err_invalid_config
        S3ErrorKind.AuthFailed -> Res.string.settings_sync_err_auth
        S3ErrorKind.BucketNotFound -> Res.string.settings_sync_err_bucket_not_found
        S3ErrorKind.ClockSkew -> Res.string.settings_sync_err_clock_skew
        S3ErrorKind.Network -> Res.string.settings_sync_err_network
        else -> Res.string.settings_sync_err_generic
    }
    else -> Res.string.settings_sync_err_generic
}

fun s3ErrorDetailFor(error: Throwable, messageRes: StringResource): String? =
    if (messageRes == Res.string.settings_sync_err_generic) {
        error.message?.takeIf { it.isNotBlank() }
    } else {
        null
    }

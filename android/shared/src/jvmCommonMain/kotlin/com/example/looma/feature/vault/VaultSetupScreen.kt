package com.example.looma.feature.vault

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_folder
import com.example.looma.shared.resources.settings_vault_unavailable
import com.example.looma.shared.resources.vault_permission_all_files
import com.example.looma.shared.resources.vault_permission_storage
import com.example.looma.shared.resources.vault_setup_change
import com.example.looma.shared.resources.vault_setup_choose
import com.example.looma.shared.resources.vault_setup_confirm
import com.example.looma.shared.resources.vault_setup_connected
import com.example.looma.shared.resources.vault_setup_connecting
import com.example.looma.shared.resources.vault_setup_current_label
import com.example.looma.shared.resources.vault_setup_error_generic
import com.example.looma.shared.resources.vault_setup_error_settings
import com.example.looma.shared.resources.vault_setup_error_uri
import com.example.looma.shared.resources.vault_setup_pending_hint
import com.example.looma.shared.resources.vault_setup_pending_label
import com.example.looma.shared.resources.vault_setup_previous
import com.example.looma.shared.resources.vault_setup_reselect
import com.example.looma.shared.resources.vault_setup_subtitle
import com.example.looma.shared.resources.vault_setup_title
import com.example.looma.shared.resources.vault_setup_unnamed_folder
import com.example.looma.core.ui.components.ErrorBanner
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeatureActionStyle
import com.example.looma.core.ui.components.FeaturePage
import com.example.looma.core.ui.components.FeatureStatus
import com.example.looma.core.ui.components.FeatureStatusCard
import com.example.looma.core.ui.theme.LoomaTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.looma.core.vault.VaultStorageAccess

@Composable
fun VaultSetupRoute(
    viewModel: VaultSetupViewModel,
    storage: VaultStorageAccess,
    onConnected: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val chooseFolder = rememberVaultFolderChooser(storage, viewModel::onFolderPicked, viewModel::showError)
    val currentOnConnected by rememberUpdatedState(onConnected)

    if (uiState.connected) {
        LaunchedEffect(Unit) {
            currentOnConnected()
        }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = uiState.isBusy,
        onBackCompleted = {},
    )

    VaultSetupScreen(
        selectedFolderName = uiState.selectedFolderName,
        currentFolderName = uiState.currentFolderName,
        isInitializing = uiState.isInitializing,
        isBusy = uiState.isBusy,
        error = uiState.error,
        onChooseFolderClick = {
            viewModel.clearError()
            chooseFolder()
        },
        onConfirmClick = viewModel::confirm,
        modifier = modifier,
    )
}

@Composable
fun VaultSetupScreen(
    onChooseFolderClick: () -> Unit,
    onConfirmClick: () -> Unit = {},
    selectedFolderName: String? = null,
    currentFolderName: String? = null,
    isInitializing: Boolean = false,
    isBusy: Boolean = false,
    error: VaultSetupError? = null,
    modifier: Modifier = Modifier,
) {
    val content = when {
        isInitializing -> VaultContent.Loading
        selectedFolderName != null -> VaultContent.Pending(selectedFolderName, currentFolderName)
        currentFolderName != null -> VaultContent.Current(currentFolderName)
        else -> VaultContent.Empty
    }
    val motion = MaterialTheme.motionScheme

    FeaturePage(
        iconRes = Res.drawable.ic_folder,
        title = stringResource(Res.string.vault_setup_title),
        subtitle = stringResource(Res.string.vault_setup_subtitle),
        modifier = modifier,
        actions = {
            when (content) {
                VaultContent.Loading -> Unit
                VaultContent.Empty -> FeatureAction(
                    text = stringResource(Res.string.vault_setup_choose),
                    onClick = onChooseFolderClick,
                    enabled = !isBusy,
                )
                is VaultContent.Pending, is VaultContent.Current -> {
                    FeatureAction(
                        text = stringResource(
                            if (content is VaultContent.Pending) Res.string.vault_setup_reselect else Res.string.vault_setup_change,
                        ),
                        onClick = onChooseFolderClick,
                        style = FeatureActionStyle.Tonal,
                        enabled = !isBusy,
                    )
                    FeatureAction(
                        text = stringResource(if (isBusy) Res.string.vault_setup_connecting else Res.string.vault_setup_confirm),
                        onClick = onConfirmClick,
                        enabled = !isBusy,
                    )
                }
            }
        },
    ) {
        FeatureStatusCard(
            status = vaultStatus(content),
            loading = content == VaultContent.Loading,
        )
        AnimatedVisibility(
            visible = error != null,
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.fastEffectsSpec()),
        ) {
            ErrorBanner(
                message = vaultErrorText(error),
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
fun vaultErrorText(error: VaultSetupError?): String = stringResource(
    when (error) {
        VaultSetupError.INVALID_FOLDER -> Res.string.vault_setup_error_uri
        VaultSetupError.STORAGE_SETTINGS -> Res.string.vault_setup_error_settings
        VaultSetupError.PERMISSION_ALL_FILES -> Res.string.vault_permission_all_files
        VaultSetupError.PERMISSION_STORAGE -> Res.string.vault_permission_storage
        VaultSetupError.UNAVAILABLE -> Res.string.settings_vault_unavailable
        VaultSetupError.GENERIC, null -> Res.string.vault_setup_error_generic
    },
)

private sealed interface VaultContent {
    data object Loading : VaultContent
    data object Empty : VaultContent
    data class Pending(val name: String, val previous: String?) : VaultContent
    data class Current(val name: String) : VaultContent
}

@Composable
private fun vaultStatus(content: VaultContent): FeatureStatus? = when (content) {
    VaultContent.Loading, VaultContent.Empty -> null
    is VaultContent.Pending -> FeatureStatus(
        label = stringResource(Res.string.vault_setup_pending_label),
        title = folderTitle(content.name),
        detail = stringResource(Res.string.vault_setup_pending_hint),
        note = content.previous?.let { stringResource(Res.string.vault_setup_previous, it) },
    )
    is VaultContent.Current -> FeatureStatus(
        label = stringResource(Res.string.vault_setup_current_label),
        title = folderTitle(content.name),
        detail = stringResource(Res.string.vault_setup_connected),
    )
}

@Composable
private fun folderTitle(name: String): String = name.ifBlank { stringResource(Res.string.vault_setup_unnamed_folder) }

@Preview(name = "未连接", showBackground = true)
@Composable
private fun EmptyPreview() {
    LoomaTheme(dynamicColor = false) { VaultSetupScreen(onChooseFolderClick = {}) }
}

@Preview(name = "待连接", showBackground = true)
@Composable
private fun PendingPreview() {
    LoomaTheme(dynamicColor = false) {
        VaultSetupScreen(
            onChooseFolderClick = {},
            selectedFolderName = "My Markdown Vault",
        )
    }
}

@Preview(name = "已连接", showBackground = true)
@Composable
private fun CurrentPreview() {
    LoomaTheme(dynamicColor = false) {
        VaultSetupScreen(
            onChooseFolderClick = {},
            currentFolderName = "My Markdown Vault",
        )
    }
}

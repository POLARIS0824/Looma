package com.example.looma.feature.vault

import androidx.compose.runtime.Composable
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File

@Composable
expect fun rememberVaultFolderChooser(
    storage: VaultStorageAccess,
    onPicked: (File) -> Unit,
    onError: (VaultSetupError) -> Unit,
): () -> Unit

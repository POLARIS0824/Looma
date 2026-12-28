package com.example.looma.feature.vault

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.example.looma.core.ui.picker.rememberDirectoryPicker
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File

@Composable
actual fun rememberVaultFolderChooser(
    storage: VaultStorageAccess,
    onPicked: (File) -> Unit,
    onError: (VaultSetupError) -> Unit,
): () -> Unit {
    val currentOnPicked by rememberUpdatedState(onPicked)
    val openDirectoryPicker = rememberDirectoryPicker(storage = storage) { directory ->
        if (directory != null) currentOnPicked(directory)
    }
    return remember(openDirectoryPicker) { openDirectoryPicker }
}

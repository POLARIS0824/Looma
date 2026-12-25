package com.example.looma.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.example.looma.core.model.FolderPath
import com.example.looma.core.ui.picker.rememberDirectoryPicker
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File

@Composable
internal fun rememberMoveTargetPicker(
    storage: VaultStorageAccess,
    vaultRoot: String?,
    onPicked: (FolderPath?) -> Unit,
): () -> Unit {
    val currentVaultRoot by rememberUpdatedState(vaultRoot)
    val currentOnPicked by rememberUpdatedState(onPicked)
    return rememberDirectoryPicker(storage = storage) { directory ->
        val target = currentVaultRoot?.let { root -> directory?.folderPathWithin(root) }
        currentOnPicked(target)
    }
}

internal fun File.folderPathWithin(root: String): FolderPath? {
    val canonicalRoot = runCatching { File(root).canonicalFile }.getOrNull() ?: return null
    val canonicalTarget = runCatching { canonicalFile }.getOrNull() ?: return null
    if (canonicalTarget == canonicalRoot) return FolderPath.Root
    val rootPath = canonicalRoot.toPath()
    val targetPath = canonicalTarget.toPath()
    if (!targetPath.startsWith(rootPath)) return null
    val relative = canonicalTarget.relativeTo(canonicalRoot).invariantSeparatorsPath
    if (relative.isEmpty()) return FolderPath.Root
    if (relative.split('/').any { it.isEmpty() || it.startsWith('.') }) return null
    return FolderPath(relative)
}

package com.example.looma.feature.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.example.looma.core.model.FolderPath
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberMoveTargetPicker(
    storage: VaultStorageAccess,
    vaultRoot: String?,
    onPicked: (FolderPath?) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentStorage by rememberUpdatedState(storage)
    val currentVaultRoot by rememberUpdatedState(vaultRoot)
    val currentOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val target = withContext(Dispatchers.IO) {
                currentVaultRoot?.let { root ->
                    currentStorage.resolveVaultDirectory(uri)?.folderPathWithin(root)
                }
            }
            currentOnPicked(target)
        }
    }
    return remember(launcher) { { launcher.launch(null) } }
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

package com.example.looma.feature.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import com.example.looma.core.model.FolderPath
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File

@Composable
internal fun rememberMoveTargetPicker(
    storage: VaultStorageAccess,
    vaultRoot: String?,
    onPicked: (FolderPath?) -> Unit,
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val target = vaultRoot?.let { root ->
            storage.resolveVaultDirectory(uri)?.folderPathWithin(root)
        }
        onPicked(target)
    }
    return { launcher.launch(null) }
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

package com.example.looma.desktop

import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultStatus
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class DesktopVaultProvider(
    initialDirectory: File? = null,
) : VaultProvider {
    private val _status = MutableStateFlow<VaultStatus>(VaultStatus.None)
    val status: StateFlow<VaultStatus> = _status.asStateFlow()

    init {
        if (initialDirectory != null) {
            connect(initialDirectory)
        }
    }

    fun connect(directory: File): Vault {
        val canonical = directory.canonicalFile
        if (!canonical.exists()) {
            canonical.mkdirs()
        }
        val vault = Vault(
            id = VaultId(UUID.nameUUIDFromBytes(canonical.path.toByteArray(Charsets.UTF_8)).toString()),
            rootPath = canonical.path,
        )
        _status.value = VaultStatus.Ready(vault)
        return vault
    }

    override suspend fun requireCurrentVault(): Vault =
        (_status.value as? VaultStatus.Ready)?.vault ?: error("vault is not ready: ${_status.value}")
}

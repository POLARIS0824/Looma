package com.example.looma.desktop

import com.example.looma.core.model.Vault
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProblem
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStatus
import com.example.looma.core.vault.VaultStorageAccess
import java.awt.Window
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class DesktopVaultProvider(
    initialDirectory: File? = null,
    defaultDirectory: File? = null,
    appPaths: AppPaths = AppPaths(),
    val storage: VaultStorageAccess = VaultStorageAccess(),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : VaultProvider {
    val repository: VaultRepository = VaultRepository(appPaths, storage, scope)
    override val currentVault: Flow<Vault?> get() = repository.currentVault
    val status: StateFlow<VaultStatus> = repository.status

    init {
        if (initialDirectory != null) {
            connect(initialDirectory)
        } else if (defaultDirectory != null) {
            val persisted = runBlocking { repository.currentVault.first() }
            if (persisted == null) {
                connect(defaultDirectory)
            }
        }
    }

    fun connect(directory: File): Vault {
        val canonical = directory.canonicalFile
        if (!canonical.exists()) {
            canonical.mkdirs()
        }
        val problem = runBlocking { repository.connect(canonical) }
        require(problem == null) { "Vault directory is not usable: $problem" }
        return runBlocking { repository.requireCurrentVault() }
    }

    suspend fun connectValidated(directory: File): VaultProblem? {
        val canonical = directory.canonicalFile
        if (!canonical.exists()) {
            canonical.mkdirs()
        }
        return repository.connect(canonical)
    }

    fun pickDirectory(
        initialDirectory: File? = null,
        ownerWindow: Window? = null,
    ): File? = storage.pickVaultDirectory(
        initialDirectory = initialDirectory,
        ownerWindow = ownerWindow,
    )

    override suspend fun requireCurrentVault(): Vault = repository.requireCurrentVault()
}

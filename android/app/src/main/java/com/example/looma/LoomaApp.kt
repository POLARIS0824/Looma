package com.example.looma

import android.app.Application
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LoomaApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val vaultStorage by lazy { VaultStorageAccess(this) }
    val vaults by lazy { VaultRepository(this, vaultStorage, appScope) }
}
package com.example.looma.core.vault

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.defaultMaxPathLength
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.LoomaPreferencesDataStore
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

class VaultRepository(
    appPaths: AppPaths,
    private val storage: VaultStorageAccess,
    scope: CoroutineScope,
    private val maxPathLength: Int? = defaultMaxPathLength(),
) : VaultProvider {
    private val dataStore: DataStore<Preferences> = LoomaPreferencesDataStore.getOrCreate(appPaths, STORE_NAME)
    private val refreshes = MutableStateFlow(0)

    override val currentVault: Flow<Vault?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.activeVault() }
        .distinctUntilChanged()

    val status: StateFlow<VaultStatus> = combine(currentVault, refreshes) { vault, _ -> statusOf(vault) }
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.Eagerly, VaultStatus.Checking)

    fun refresh() {
        refreshes.update { it + 1 }
    }

    suspend fun connect(directory: File): VaultProblem? = withContext(Dispatchers.IO) {
        storage.problemWith(directory)?.let { return@withContext it }
        val path = directory.canonicalPath
        if (maxPathLength != null && path.length > maxPathLength) {
            return@withContext VaultProblem.PathTooLong
        }
        dataStore.edit { preferences ->
            val idKey = idKeyFor(path)
            preferences[idKey] = preferences[idKey] ?: UUID.randomUUID().toString()
            preferences[ACTIVE_PATH] = path
        }
        null
    }

    override suspend fun requireCurrentVault(): Vault = withContext(Dispatchers.IO) {
        val status = statusOf(currentVault.first())
        (status as? VaultStatus.Ready)?.vault ?: error("vault is not ready: $status")
    }

    private fun statusOf(vault: Vault?): VaultStatus {
        if (vault == null) return VaultStatus.None
        if (maxPathLength != null && vault.rootPath.length > maxPathLength) {
            return VaultStatus.Unavailable(vault, VaultProblem.PathTooLong)
        }
        val problem = storage.problemWith(File(vault.rootPath)) ?: return VaultStatus.Ready(vault)
        return VaultStatus.Unavailable(vault, problem)
    }

    private fun Preferences.activeVault(): Vault? {
        val path = this[ACTIVE_PATH] ?: return null
        val id = this[idKeyFor(path)] ?: return null
        return Vault(VaultId(id), path)
    }

    companion object {
        const val STORE_NAME = "looma_vault_settings"
        private val ACTIVE_PATH = stringPreferencesKey("active_vault_path")
        private fun idKeyFor(path: String) = stringPreferencesKey("vault_id_for:$path")
    }
}

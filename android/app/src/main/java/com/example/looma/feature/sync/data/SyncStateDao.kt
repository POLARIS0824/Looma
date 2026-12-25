package com.example.looma.feature.sync.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
internal interface SyncStateDao {

    @Query("SELECT * FROM sync_entry WHERE vaultId = :vaultId AND targetKey = :targetKey")
    suspend fun entriesFor(vaultId: String, targetKey: String): List<SyncEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: SyncEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(entries: List<SyncEntryEntity>)

    @Query("DELETE FROM sync_entry WHERE vaultId = :vaultId AND targetKey = :targetKey AND path = :path")
    suspend fun deleteEntry(vaultId: String, targetKey: String, path: String)

    @Query("DELETE FROM sync_entry WHERE vaultId = :vaultId AND targetKey = :targetKey AND path IN (:paths)")
    suspend fun deleteEntries(vaultId: String, targetKey: String, paths: List<String>)

    @Transaction
    suspend fun applyBaselineDelta(
        vaultId: String,
        targetKey: String,
        upserts: List<SyncEntryEntity>,
        deletes: List<String>,
    ) {
        if (upserts.isNotEmpty()) {
            upsertEntries(upserts)
        }
        if (deletes.isNotEmpty()) {
            deletes.chunked(MAX_SQL_DELETE_PATHS).forEach { chunk ->
                deleteEntries(vaultId, targetKey, chunk)
            }
        }
    }

    @Query("SELECT * FROM sync_vault_state WHERE vaultId = :vaultId AND targetKey = :targetKey")
    fun observeVaultState(vaultId: String, targetKey: String): Flow<SyncVaultStateEntity?>

    @Query("SELECT * FROM sync_vault_state WHERE vaultId = :vaultId AND targetKey = :targetKey")
    suspend fun getVaultState(vaultId: String, targetKey: String): SyncVaultStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVaultState(state: SyncVaultStateEntity)

    companion object {
        const val MAX_SQL_DELETE_PATHS = 500
    }
}

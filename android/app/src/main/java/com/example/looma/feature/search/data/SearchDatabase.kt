package com.example.looma.feature.search.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert

@Entity(tableName = "search_history", primaryKeys = ["vaultId", "key"])
internal data class SearchHistoryEntity(
    val vaultId: String,
    val key: String,
    val query: String,
    val lastUsedAt: Long,
)

@Dao
internal interface SearchHistoryDao {
    @Query("SELECT query FROM search_history WHERE vaultId = :vaultId ORDER BY lastUsedAt DESC LIMIT :limit")
    suspend fun recent(vaultId: String, limit: Int): List<String>

    @Upsert
    suspend fun upsert(entry: SearchHistoryEntity)

    @Query(
        """
        DELETE FROM search_history
        WHERE vaultId = :vaultId AND key NOT IN (
            SELECT key FROM search_history WHERE vaultId = :vaultId ORDER BY lastUsedAt DESC LIMIT :keep
        )
        """,
    )
    suspend fun prune(vaultId: String, keep: Int)
}

@Entity(tableName = "weave_feedback", primaryKeys = ["vaultId", "sourcePath", "targetPath"])
internal data class WeaveFeedbackEntity(
    val vaultId: String,
    val sourcePath: String,
    val targetPath: String,
    val state: String,
    val updatedAt: Long,
)

internal data class WeaveFeedbackRow(
    val targetPath: String,
    val state: String,
)

@Dao
internal interface WeaveFeedbackDao {
    @Query("SELECT targetPath, state FROM weave_feedback WHERE vaultId = :vaultId AND sourcePath = :sourcePath")
    suspend fun entriesFor(vaultId: String, sourcePath: String): List<WeaveFeedbackRow>

    @Query("SELECT state FROM weave_feedback WHERE vaultId = :vaultId AND sourcePath = :sourcePath AND targetPath = :targetPath")
    suspend fun stateOf(vaultId: String, sourcePath: String, targetPath: String): String?

    @Upsert
    suspend fun upsert(entry: WeaveFeedbackEntity)

    @Query("DELETE FROM weave_feedback WHERE vaultId = :vaultId AND sourcePath = :sourcePath AND targetPath = :targetPath")
    suspend fun delete(vaultId: String, sourcePath: String, targetPath: String)

    @Query("DELETE FROM weave_feedback WHERE vaultId = :vaultId AND sourcePath = :sourcePath AND state = :state")
    suspend fun deleteByState(vaultId: String, sourcePath: String, state: String): Int

    @Transaction
    suspend fun togglePin(
        vaultId: String,
        sourcePath: String,
        targetPath: String,
        pinnedState: String,
        updatedAt: Long,
    ): Boolean {
        val currentlyPinned = stateOf(vaultId, sourcePath, targetPath) == pinnedState
        if (currentlyPinned) {
            delete(vaultId, sourcePath, targetPath)
        } else {
            upsert(
                WeaveFeedbackEntity(
                    vaultId = vaultId,
                    sourcePath = sourcePath,
                    targetPath = targetPath,
                    state = pinnedState,
                    updatedAt = updatedAt,
                ),
            )
        }
        return !currentlyPinned
    }
}

@Database(
    entities = [SearchHistoryEntity::class, WeaveFeedbackEntity::class],
    version = 1,
    exportSchema = true,
)
internal abstract class SearchDatabase : RoomDatabase() {
    abstract fun history(): SearchHistoryDao
    abstract fun weaveFeedback(): WeaveFeedbackDao

    companion object {
        fun build(context: Context): SearchDatabase =
            Room.databaseBuilder(context.applicationContext, SearchDatabase::class.java, "looma_search.db")
                .build()
    }
}

package com.example.looma.feature.search.data

import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.sqliteBusyTimeoutCallback
import com.example.looma.core.storage.storageIoDispatcher

@Entity(tableName = "search_history", primaryKeys = ["vaultId", "key"])
data class SearchHistoryEntity(
    val vaultId: String,
    val key: String,
    val query: String,
    val lastUsedAt: Long,
)

@Dao
interface SearchHistoryDao {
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
data class WeaveFeedbackEntity(
    val vaultId: String,
    val sourcePath: String,
    val targetPath: String,
    val state: String,
    val updatedAt: Long,
)

data class WeaveFeedbackRow(
    val targetPath: String,
    val state: String,
)

@Dao
interface WeaveFeedbackDao {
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
@ConstructedBy(SearchDatabaseConstructor::class)
abstract class SearchDatabase : RoomDatabase() {
    abstract fun history(): SearchHistoryDao
    abstract fun weaveFeedback(): WeaveFeedbackDao

    companion object {
        const val DATABASE_NAME = "looma_search.db"

        fun build(appPaths: AppPaths): SearchDatabase =
            createSearchDatabaseBuilder(appPaths)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(storageIoDispatcher)
                .addCallback(sqliteBusyTimeoutCallback())
                .build()
    }
}

@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object SearchDatabaseConstructor : RoomDatabaseConstructor<SearchDatabase> {
    override fun initialize(): SearchDatabase
}

expect fun createSearchDatabaseBuilder(appPaths: AppPaths): RoomDatabase.Builder<SearchDatabase>

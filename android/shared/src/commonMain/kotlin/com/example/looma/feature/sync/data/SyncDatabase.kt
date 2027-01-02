package com.example.looma.feature.sync.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.sqliteBusyTimeoutCallback
import com.example.looma.core.storage.storageIoDispatcher

@Database(
    entities = [
        SyncEntryEntity::class,
        SyncVaultStateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(SyncDatabaseConstructor::class)
abstract class SyncDatabase : RoomDatabase() {
    abstract fun syncStateDao(): SyncStateDao

    companion object {
        const val DATABASE_NAME = "looma_sync.db"

        fun build(appPaths: AppPaths): SyncDatabase =
            createSyncDatabaseBuilder(appPaths)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(storageIoDispatcher)
                .addCallback(sqliteBusyTimeoutCallback())
                .build()
    }
}

@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object SyncDatabaseConstructor : RoomDatabaseConstructor<SyncDatabase> {
    override fun initialize(): SyncDatabase
}

expect fun createSyncDatabaseBuilder(appPaths: AppPaths): RoomDatabase.Builder<SyncDatabase>

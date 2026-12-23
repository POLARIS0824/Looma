package com.example.looma.feature.sync.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SyncEntryEntity::class,
        SyncVaultStateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
internal abstract class SyncDatabase : RoomDatabase() {
    abstract fun syncStateDao(): SyncStateDao

    companion object {
        fun build(context: Context): SyncDatabase =
            Room.databaseBuilder(context.applicationContext, SyncDatabase::class.java, "looma_sync.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}

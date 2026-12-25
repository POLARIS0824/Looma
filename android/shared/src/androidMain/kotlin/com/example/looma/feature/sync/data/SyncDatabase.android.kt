package com.example.looma.feature.sync.data

import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.looma.core.storage.AppPaths

actual fun createSyncDatabaseBuilder(appPaths: AppPaths): RoomDatabase.Builder<SyncDatabase> =
    Room.databaseBuilder<SyncDatabase>(
        context = appPaths.applicationContext,
        name = appPaths.databasePath(SyncDatabase.DATABASE_NAME),
    )

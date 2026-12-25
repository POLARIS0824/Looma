package com.example.looma.core.index.db

import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.looma.core.storage.AppPaths

actual fun createIndexDatabaseBuilder(appPaths: AppPaths): RoomDatabase.Builder<IndexDatabase> =
    Room.databaseBuilder<IndexDatabase>(
        context = appPaths.applicationContext,
        name = appPaths.databasePath(IndexDatabase.DATABASE_NAME),
    )

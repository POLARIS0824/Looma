package com.example.looma.feature.search.data

import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.looma.core.storage.AppPaths

actual fun createSearchDatabaseBuilder(appPaths: AppPaths): RoomDatabase.Builder<SearchDatabase> =
    Room.databaseBuilder<SearchDatabase>(
        context = appPaths.applicationContext,
        name = appPaths.databasePath(SearchDatabase.DATABASE_NAME),
    )

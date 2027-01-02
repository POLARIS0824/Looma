package com.example.looma.core.index.db

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.storage.sqliteBusyTimeoutCallback
import com.example.looma.core.storage.storageIoDispatcher

@Database(
    entities = [IndexedNoteEntity::class, NoteTagEntity::class, NoteLinkEntity::class],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(IndexDatabaseConstructor::class)
abstract class IndexDatabase : RoomDatabase() {
    abstract fun dao(): IndexDao

    companion object {
        const val DATABASE_NAME = "looma_index.db"

        fun build(appPaths: AppPaths): IndexDatabase =
            createIndexDatabaseBuilder(appPaths)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(storageIoDispatcher)
                .addCallback(sqliteBusyTimeoutCallback())
                .build()
    }
}

@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object IndexDatabaseConstructor : RoomDatabaseConstructor<IndexDatabase> {
    override fun initialize(): IndexDatabase
}

expect fun createIndexDatabaseBuilder(appPaths: AppPaths): RoomDatabase.Builder<IndexDatabase>

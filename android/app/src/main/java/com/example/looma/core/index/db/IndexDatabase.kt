package com.example.looma.core.index.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [IndexedNoteEntity::class, NoteTagEntity::class, NoteLinkEntity::class],
    version = 1,
    exportSchema = true,
)
internal abstract class IndexDatabase : RoomDatabase() {
    abstract fun dao(): IndexDao

    companion object {
        fun build(context: Context): IndexDatabase =
            Room.databaseBuilder(context.applicationContext, IndexDatabase::class.java, "looma_index.db")
                .build()
    }
}
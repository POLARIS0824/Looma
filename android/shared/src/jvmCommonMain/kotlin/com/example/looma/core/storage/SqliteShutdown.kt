package com.example.looma.core.storage

import androidx.room.RoomDatabase
import androidx.room.execSQL
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import java.util.Collections
import java.util.WeakHashMap
import kotlinx.coroutines.runBlocking

private val closedRoomDatabases = Collections.newSetFromMap(WeakHashMap<RoomDatabase, Boolean>())

fun RoomDatabase.checkpointWalBestEffort() {
    runCatching {
        runBlocking {
            useWriterConnection { transactor ->
                transactor.execSQL(PRAGMA_WAL_CHECKPOINT_TRUNCATE)
            }
        }
    }
}

fun RoomDatabase.checkpointAndCloseBestEffort() {
    synchronized(this) {
        val alreadyClosed = synchronized(closedRoomDatabases) { !closedRoomDatabases.add(this) }
        if (alreadyClosed) return
        checkpointWalBestEffort()
        runCatching { close() }
    }
}

fun SQLiteConnection.checkpointWalBestEffort() {
    runCatching {
        execSQL(PRAGMA_WAL_CHECKPOINT_TRUNCATE)
    }
}

package com.example.looma.core.storage

import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

const val SQLITE_BUSY_TIMEOUT_MS = 5_000
const val PRAGMA_BUSY_TIMEOUT = "PRAGMA busy_timeout=$SQLITE_BUSY_TIMEOUT_MS"
const val PRAGMA_WAL_CHECKPOINT_TRUNCATE = "PRAGMA wal_checkpoint(TRUNCATE)"

fun sqliteBusyTimeoutCallback(timeoutMs: Int = SQLITE_BUSY_TIMEOUT_MS): RoomDatabase.Callback =
    object : RoomDatabase.Callback() {
        override fun onOpen(connection: SQLiteConnection) {
            connection.execSQL("PRAGMA busy_timeout=$timeoutMs")
        }
    }

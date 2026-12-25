package com.example.looma.core.storage

import kotlinx.coroutines.CoroutineDispatcher

expect class AppPaths {
    fun databasePath(name: String): String
    fun dataStorePath(name: String): String
    fun noBackupSubdirPath(name: String): String
    fun cacheSubdirPath(name: String): String
}

expect val storageIoDispatcher: CoroutineDispatcher

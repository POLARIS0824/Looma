package com.example.looma.core.storage

import android.content.Context
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

actual class AppPaths(context: Context) {
    val applicationContext: Context = context.applicationContext

    actual fun databasePath(name: String): String =
        applicationContext.getDatabasePath(name).absolutePath

    actual fun dataStorePath(name: String): String =
        File(File(applicationContext.filesDir, "datastore"), "$name.preferences_pb").absolutePath

    actual fun noBackupSubdirPath(name: String): String =
        File(applicationContext.noBackupFilesDir, name).absolutePath

    actual fun cacheSubdirPath(name: String): String =
        File(applicationContext.cacheDir, name).absolutePath
}

actual val storageIoDispatcher: CoroutineDispatcher = Dispatchers.IO

package com.example.looma.core.storage

import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

actual class AppPaths(
    val baseDir: File = defaultDesktopAppDataDir(),
) {
    actual fun databasePath(name: String): String {
        val dir = File(baseDir, "databases").apply { mkdirs() }
        return File(dir, name).absolutePath
    }

    actual fun dataStorePath(name: String): String {
        val dir = File(baseDir, "datastore").apply { mkdirs() }
        return File(dir, "$name.preferences_pb").absolutePath
    }

    actual fun noBackupSubdirPath(name: String): String =
        File(baseDir, name).apply { mkdirs() }.absolutePath

    actual fun cacheSubdirPath(name: String): String =
        File(File(baseDir, "cache"), name).apply { mkdirs() }.absolutePath

    companion object {
        fun defaultDesktopAppDataDir(
            osName: String = System.getProperty("os.name").orEmpty(),
            localAppData: String? = System.getenv("LOCALAPPDATA"),
            xdgDataHome: String? = System.getenv("XDG_DATA_HOME"),
            userHome: String = System.getProperty("user.home").orEmpty(),
        ): File {
            val lowerOs = osName.lowercase()
            return when {
                lowerOs.contains("win") -> {
                    val root = localAppData?.takeIf { it.isNotBlank() }
                        ?.let(::File)
                        ?: File(File(userHome, "AppData"), "Local")
                    File(root, "Looma")
                }
                lowerOs.contains("mac") -> {
                    File(File(File(userHome, "Library"), "Application Support"), "Looma")
                }
                else -> {
                    val root = xdgDataHome?.takeIf { it.isNotBlank() }
                        ?.let(::File)
                        ?: File(File(userHome, ".local"), "share")
                    File(root, "Looma")
                }
            }
        }
    }
}

actual val storageIoDispatcher: CoroutineDispatcher = Dispatchers.IO

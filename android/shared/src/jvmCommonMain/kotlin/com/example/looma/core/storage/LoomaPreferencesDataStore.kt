package com.example.looma.core.storage

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import okio.Path.Companion.toPath

object LoomaPreferencesDataStore {
    private val instances = ConcurrentHashMap<String, DataStore<Preferences>>()

    fun getOrCreate(appPaths: AppPaths, name: String): DataStore<Preferences> {
        val file = File(appPaths.dataStorePath(name))
        file.parentFile?.mkdirs()
        val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return instances.computeIfAbsent(key) {
            PreferenceDataStoreFactory.createWithPath(
                corruptionHandler = ReplaceFileCorruptionHandler { error ->
                    System.err.println(
                        "LoomaPreferencesDataStore: resetting corrupted preferences '$name' at $key: ${error.message}",
                    )
                    emptyPreferences()
                },
                produceFile = { key.toPath() },
            )
        }
    }
}

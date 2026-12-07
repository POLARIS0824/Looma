package com.example.looma.feature.search.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.looma.core.localmodel.EmbeddingBackend
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.searchDataStore: DataStore<Preferences> by preferencesDataStore(name = "looma_search")

class SearchPreferences(context: Context) {
    private val dataStore = context.applicationContext.searchDataStore

    val embeddingBackend: Flow<EmbeddingBackend> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { preferences ->
            val stored = preferences[KEY_EMBEDDING_BACKEND]
            EmbeddingBackend.entries.firstOrNull { it.name == stored } ?: EmbeddingBackend.CPU
        }
        .distinctUntilChanged()

    suspend fun setEmbeddingBackend(backend: EmbeddingBackend) {
        dataStore.edit { it[KEY_EMBEDDING_BACKEND] = backend.name }
    }

    private companion object {
        val KEY_EMBEDDING_BACKEND = stringPreferencesKey("key_embedding_backend")
    }
}

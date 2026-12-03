package com.example.looma.feature.note.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.looma.feature.note.domain.ToolbarItem
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// 持久化保存和读取笔记编辑器的用户偏好（NoteEditorPrefs：是否显示内联标题 showInlineTitle、
// 是否保留空笔记 keepEmptyNotes、格式工具栏顺序 toolbarOrder

private val Context.noteEditorDataStore: DataStore<Preferences> by preferencesDataStore(name = "note_editor")

data class NoteEditorPrefs(
    val showInlineTitle: Boolean = true,
    val keepEmptyNotes: Boolean = false,
    val toolbarOrder: List<ToolbarItem> = ToolbarItem.DEFAULT_ORDER,
)

class NoteEditorPreferences(context: Context) {
    private val dataStore = context.applicationContext.noteEditorDataStore

    val prefs: Flow<NoteEditorPrefs> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            NoteEditorPrefs(
                showInlineTitle = p[SHOW_INLINE_TITLE] ?: true,
                keepEmptyNotes = p[KEEP_EMPTY_NOTES] ?: false,
                toolbarOrder = ToolbarOrder.restore(p[TOOLBAR_ORDER]),
            )
        }
        .distinctUntilChanged()

    suspend fun setShowInlineTitle(value: Boolean) {
        dataStore.edit { it[SHOW_INLINE_TITLE] = value }
    }

    suspend fun setKeepEmptyNotes(value: Boolean) {
        dataStore.edit { it[KEEP_EMPTY_NOTES] = value }
    }

    suspend fun setToolbarOrder(order: List<ToolbarItem>) {
        val existing = order.distinct()
        val normalized = existing + ToolbarItem.DEFAULT_ORDER.filter { it !in existing }
        dataStore.edit { it[TOOLBAR_ORDER] = ToolbarOrder.encode(normalized) }
    }

    private companion object {
        val SHOW_INLINE_TITLE = booleanPreferencesKey("show_inline_title")
        val KEEP_EMPTY_NOTES = booleanPreferencesKey("keep_empty_notes")
        val TOOLBAR_ORDER = stringPreferencesKey("toolbar_order")
    }
}

package com.example.looma.feature.note.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.feature.note.data.NoteEditorPreferences
import com.example.looma.feature.note.data.NoteEditorPrefs
import com.example.looma.feature.note.domain.ToolbarItem
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NoteEditorSettingsViewModel internal constructor(
    private val prefs: NoteEditorPreferences,
) : ViewModel() {
    val uiState: StateFlow<NoteEditorPrefs> = prefs.prefs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NoteEditorPrefs(),
    )

    fun setShowInlineTitle(show: Boolean) {
        viewModelScope.launch { prefs.setShowInlineTitle(show) }
    }

    fun setKeepEmptyNotes(keep: Boolean) {
        viewModelScope.launch { prefs.setKeepEmptyNotes(keep) }
    }

    fun setToolbarOrder(order: List<ToolbarItem>) {
        viewModelScope.launch { prefs.setToolbarOrder(order) }
    }

    companion object {
        internal fun factory(prefs: NoteEditorPreferences): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { NoteEditorSettingsViewModel(prefs) }
            }
    }
}

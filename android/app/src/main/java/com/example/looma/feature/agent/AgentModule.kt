package com.example.looma.feature.agent

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.feature.agent.data.AdkAgentRuntime
import com.example.looma.feature.agent.data.AgentPreferences
import com.example.looma.feature.agent.ui.AgentViewModel
import com.example.looma.feature.search.api.NoteSearch

class AgentModule(
    context: Context,
    private val notes: NoteStore,
    private val noteIndex: NoteIndex,
    private val vaults: VaultRepository,
    private val search: NoteSearch,
) {
    private val preferences = AgentPreferences(context.applicationContext)

    fun agentViewModelFactory(): ViewModelProvider.Factory = AgentViewModel.factory(
        preferences = preferences,
        runtime = AdkAgentRuntime(notes, noteIndex, vaults, search),
        vaults = vaults,
        notes = notes,
    )
}

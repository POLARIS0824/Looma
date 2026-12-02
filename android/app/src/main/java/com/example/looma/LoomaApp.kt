package com.example.looma

import android.app.Application
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LoomaApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val vaultStorage by lazy { VaultStorageAccess(this) }
    val vaults by lazy { VaultRepository(this, vaultStorage, appScope) }

    private val noteFiles by lazy { NoteFiles() }
    private val indexStore by lazy { IndexStore(IndexDatabase.build(this), noteFiles) }
    val notes by lazy { NoteStore(vaults, indexStore) }
    val noteIndex by lazy { NoteIndex(indexStore, noteFiles, vaults, notes, appScope) }
}

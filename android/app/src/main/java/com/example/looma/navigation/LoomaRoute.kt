package com.example.looma.navigation

import androidx.navigation3.runtime.NavKey
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.VaultId
import com.example.looma.core.vault.VaultStatus
import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
sealed interface LoomaRoute : NavKey {
    @Serializable
    data object VaultSetup : LoomaRoute

    @Serializable
    data object Home : LoomaRoute

    @Serializable
    data object Agent : LoomaRoute

    @Serializable
    data object ModelProviders : LoomaRoute

    @Serializable
    data class ModelProviderEdit(val connectionId: String? = null) : LoomaRoute

    @Serializable
    data object Trash : LoomaRoute

    @Serializable
    data object Settings : LoomaRoute

    @Serializable
    data object About : LoomaRoute

    @Serializable
    data object ImageBedSettings : LoomaRoute

    @Serializable
    data object SyncSettings : LoomaRoute

    @Serializable
    data object SemanticSearchSettings : LoomaRoute

    @Serializable
    data class Note(
        val vaultId: String,
        val relativePath: String,
        val isNew: Boolean = false,
        val visitId: String = UUID.randomUUID().toString(),
        val passage: PassageAnchor? = null,
    ) : LoomaRoute {
        fun noteId(): NoteId = NoteId(VaultId(vaultId), NotePath(relativePath))

        companion object {
            fun from(
                id: NoteId,
                isNew: Boolean = false,
                passage: PassageAnchor? = null,
            ): Note = Note(
                vaultId = id.vaultId.value,
                relativePath = id.path.relativePath,
                isNew = isNew,
                passage = passage,
            )
        }
    }
}

internal fun MutableList<NavKey>.retargetNoteVisits(from: NoteId, to: NoteId) {
    if (from == to) return
    for (index in indices) {
        val entry = this[index]
        if (entry is LoomaRoute.Note && entry.noteId() == from) {
            this[index] = entry.copy(
                vaultId = to.vaultId.value,
                relativePath = to.path.relativePath,
            )
        }
    }
}

internal fun VaultStatus.rootRoute(): LoomaRoute? = when (this) {
    VaultStatus.Checking -> null
    VaultStatus.None, is VaultStatus.Unavailable -> LoomaRoute.VaultSetup
    is VaultStatus.Ready -> LoomaRoute.Home
}

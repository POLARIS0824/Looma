package com.example.looma.feature.search.data.weave

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.feature.search.data.WeaveFeedbackDao
import com.example.looma.feature.search.data.WeaveFeedbackEntity

internal enum class WeaveFeedbackState { Pinned, Hidden }

internal class WeaveFeedbackStore internal constructor(
    private val dao: WeaveFeedbackDao,
) {
    suspend fun feedbackFor(source: NoteId): Map<NotePath, WeaveFeedbackState> = buildMap {
        for (row in dao.entriesFor(source.vaultId.value, source.path.relativePath)) {
            val state = WeaveFeedbackState.entries.firstOrNull { it.name == row.state } ?: continue
            put(NotePath(row.targetPath), state)
        }
    }

    suspend fun togglePin(source: NoteId, target: NotePath): Boolean =
        dao.togglePin(
            vaultId = source.vaultId.value,
            sourcePath = source.path.relativePath,
            targetPath = target.relativePath,
            pinnedState = WeaveFeedbackState.Pinned.name,
            updatedAt = System.currentTimeMillis(),
        )

    suspend fun hide(source: NoteId, target: NotePath) {
        dao.upsert(
            WeaveFeedbackEntity(
                vaultId = source.vaultId.value,
                sourcePath = source.path.relativePath,
                targetPath = target.relativePath,
                state = WeaveFeedbackState.Hidden.name,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun unhideAll(source: NoteId): Int =
        dao.deleteByState(
            vaultId = source.vaultId.value,
            sourcePath = source.path.relativePath,
            state = WeaveFeedbackState.Hidden.name,
        )
}

package com.example.looma.core.index

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.model.wiki.WikiNote

internal class WikiSnapshot private constructor(
    val vaultId: VaultId,
    private val entries: Map<NoteId, Entry>,
) {
    internal data class Entry(val title: String, val targets: List<String>)

    constructor(vaultId: VaultId, notes: List<IndexedNote>) : this(
        vaultId = vaultId,
        entries = notes.associate { it.id to it.wikiEntry() },
    )

    private val graph by lazy {
        WikiGraph(
            notes = entries.map { (id, entry) -> WikiNote(id, entry.title) },
            linksByNote = entries.mapValues { (_, entry) -> entry.targets },
        )
    }
    private var lastContext: Pair<NoteId, WikiContext>? = null

    fun changesWith(delta: IndexDelta): Boolean =
        delta.removed.any { NoteId(vaultId, it) in entries } ||
            delta.upserts.any { entries[it.id] != it.wikiEntry() }

    fun apply(delta: IndexDelta): WikiSnapshot {
        require(delta.vaultId == vaultId) { "Delta vault ${delta.vaultId} does not match snapshot vault $vaultId" }
        val updated = LinkedHashMap(entries)
        for (path in delta.removed) {
            updated.remove(NoteId(vaultId, path))
        }
        for (note in delta.upserts) {
            updated[note.id] = note.wikiEntry()
        }
        return WikiSnapshot(vaultId, updated)
    }

    @Synchronized
    fun context(id: NoteId): WikiContext {
        val cached = lastContext
        if (cached?.first == id) return cached.second
        return graph.context(id).also { lastContext = id to it }
    }

    companion object {
        fun fromProjection(vaultId: VaultId, entries: Map<NoteId, Entry>): WikiSnapshot =
            WikiSnapshot(vaultId, entries)

        private fun IndexedNote.wikiEntry() = Entry(title, links)
    }
}

package com.example.looma.core.model

import kotlinx.serialization.Serializable

@Serializable
data class PassageAnchor(
    val revision: String,
    val start: Int,
    val end: Int,
) {
    fun matches(revision: NoteRevision, content: CharSequence): Boolean {
        val current = (revision as? NoteRevision.Known)?.sha256 ?: return false
        return current == this.revision && start in 0..content.length && end in start..content.length
    }
}

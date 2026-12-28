package com.example.looma.feature.search.domain

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.markdown.MarkdownIndex
import com.example.looma.feature.note.api.NoteInsertion

object WeaveLinks {
    fun linkAddition(buffer: String, path: String, at: Int = buffer.length): String {
        val newline = if ("\r\n" in buffer) "\r\n" else "\n"
        val separator = when {
            at == 0 || buffer.regionMatches(at - 2 * newline.length, newline + newline, 0, 2 * newline.length) -> ""
            buffer.regionMatches(at - newline.length, newline, 0, newline.length) -> newline
            else -> newline + newline
        }
        return separator + "[[" + path + "]]" + newline
    }

    fun linkStillValid(
        buffer: String,
        insertion: NoteInsertion,
        target: NoteId,
        wiki: WikiContext,
    ): Boolean {
        val at = insertion.at
        if (at !in 0..buffer.length) return false
        if (wiki.backlinks.any { it.id == target }) return false
        val addition = insertion.text
        val links = MarkdownIndex.wikiLinks(buffer.replaceRange(at, at, addition))
        val inserted = links.singleOrNull { it.range.first in at until (at + addition.length) }
        return inserted != null && wiki.resolve(inserted.target) == target &&
            links.none { it !== inserted && wiki.resolve(it.target) == target }
    }
}

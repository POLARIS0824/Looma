package com.example.looma.core.index

import java.util.Locale

enum class NoteSort { LAST_MODIFIED, TITLE, TITLE_DESCENDING }

fun <T> List<T>.sortedByNote(sort: NoteSort, entryOf: (T) -> NoteEntry): List<T> {
    if (size <= 1) return toList()
    return when (sort) {
        NoteSort.LAST_MODIFIED -> sortedWith(
            compareByDescending<T> { entryOf(it).modifiedAt }.thenBy { entryOf(it).id.path.relativePath },
        )
        NoteSort.TITLE -> map { it to entryOf(it).title.lowercase(Locale.ROOT) }
            .sortedWith(compareBy<Pair<T, String>> { it.second }.thenBy { entryOf(it.first).id.path.relativePath })
            .map { it.first }
        NoteSort.TITLE_DESCENDING -> map { it to entryOf(it).title.lowercase(Locale.ROOT) }
            .sortedWith(
                compareByDescending<Pair<T, String>> { it.second }.thenBy { entryOf(it.first).id.path.relativePath },
            )
            .map { it.first }
    }
}

fun List<NoteEntry>.sortedByNote(sort: NoteSort): List<NoteEntry> = sortedByNote(sort) { it }

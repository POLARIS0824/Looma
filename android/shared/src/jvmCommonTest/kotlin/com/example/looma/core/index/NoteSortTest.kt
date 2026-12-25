package com.example.looma.core.index

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.parentFolder
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteSortTest {
    private val vaultId = VaultId("v1")

    private fun entry(path: String, title: String, epochSeconds: Long): NoteEntry = NoteEntry(
        id = NoteId(vaultId, NotePath(path)),
        title = title,
        modifiedAt = Instant.ofEpochSecond(epochSeconds),
        tags = emptySet(),
        coverPath = null,
        markdownSnippet = "",
    )

    @Test
    fun sortedByLastModifiedUsesNewestFirstAndRelativePathTieBreaker() {
        val entries = listOf(
            entry("b.md", "B", 100),
            entry("a.md", "A", 100),
            entry("c.md", "C", 200),
        )

        val sorted = entries.sortedByNote(NoteSort.LAST_MODIFIED)

        assertEquals(listOf("c.md", "a.md", "b.md"), sorted.map { it.id.path.relativePath })
    }

    @Test
    fun sortedByTitleAndTitleDescendingAreCaseInsensitiveWithPathTieBreaker() {
        val entries = listOf(
            entry("z.md", "beta", 100),
            entry("a.md", "Beta", 200),
            entry("m.md", "Alpha", 50),
        )

        val asc = entries.sortedByNote(NoteSort.TITLE)
        val desc = entries.sortedByNote(NoteSort.TITLE_DESCENDING)

        assertEquals(listOf("m.md", "a.md", "z.md"), asc.map { it.id.path.relativePath })
        assertEquals(listOf("a.md", "z.md", "m.md"), desc.map { it.id.path.relativePath })
    }

    @Test
    fun sortedByNoteWorksWithCustomWrapperSelector() {
        data class Wrapper(val label: String, val entry: NoteEntry)

        val items = listOf(
            Wrapper("first", entry("b.md", "Zebra", 10)),
            Wrapper("second", entry("a.md", "apple", 20)),
        )

        val sorted = items.sortedByNote(NoteSort.TITLE) { it.entry }

        assertEquals(listOf("second", "first"), sorted.map { it.label })
    }

    @Test
    fun notePathAndFolderPathComputeParentFolder() {
        assertEquals(FolderPath.Root, NotePath("root.md").parentFolder())
        assertEquals(FolderPath("work"), NotePath("work/note.md").parentFolder())
        assertEquals(FolderPath("work/2026"), NotePath("work/2026/note.md").parentFolder())

        assertEquals(FolderPath.Root, FolderPath.Root.parentFolder())
        assertEquals(FolderPath.Root, FolderPath("work").parentFolder())
        assertEquals(FolderPath("work"), FolderPath("work/2026").parentFolder())
        assertEquals(FolderPath("a/b"), FolderPath("a/b/c").parentFolder())
    }
}

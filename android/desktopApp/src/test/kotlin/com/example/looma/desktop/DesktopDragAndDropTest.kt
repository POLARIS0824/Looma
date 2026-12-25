package com.example.looma.desktop

import java.nio.file.Files
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopDragAndDropTest {

    @Test
    fun filtersAndImportsDroppedMarkdownFilesIntoVault() = runTest {
        val vaultDir = Files.createTempDirectory("looma-dnd-vault").toFile()
        val dropDir = Files.createTempDirectory("looma-dnd-files").toFile()
        try {
            val mdFile = dropDir.resolve("meeting.md").apply { writeText("# Meeting\n\nAgenda") }
            val markdownFile = dropDir.resolve("ideas.markdown").apply { writeText("Idea list") }
            val txtFile = dropDir.resolve("ignore.txt").apply { writeText("Ignored") }
            val subDir = dropDir.resolve("folder.md").apply { mkdirs() }

            val filtered = filterImportableMarkdownFiles(listOf(mdFile, markdownFile, txtFile, subDir))
            assertEquals(listOf(mdFile, markdownFile), filtered)

            val (graph, _) = createDesktopGraph(vaultDirectory = vaultDir)
            try {
                val imported = importMarkdownFiles(listOf(mdFile, markdownFile, txtFile), graph.notes)
                assertEquals(2, imported.size)
                val listing = graph.noteIndex.refresh(force = true)
                assertEquals(2, listing.items.size)
                assertEquals(setOf("Meeting", "ideas"), listing.items.map { it.title }.toSet())
            } finally {
                graph.httpClient.close()
                graph.appScope.cancel()
            }
        } finally {
            vaultDir.deleteRecursively()
            dropDir.deleteRecursively()
        }
    }
}

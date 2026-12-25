package com.example.looma.desktop

import java.nio.file.Files
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class DesktopBootstrapTest {
    @Test
    fun desktopGraphCreatesAndIndexesNotesWithoutAndroid() = runTest {
        val tempDir = Files.createTempDirectory("looma-desktop-test").toFile()
        try {
            val (graph, _) = createDesktopGraph(vaultDirectory = tempDir)
            try {
                assertNotNull(graph.httpClient)
                assertNotNull(graph.s3Client)
                val created = graph.notes.create(
                    title = "Desktop Note",
                    content = "# Desktop Note\n\nHello from KMP #desktop",
                )
                val listing = graph.noteIndex.refresh(force = true)
                assertEquals(1, listing.items.size)
                assertEquals(created.id, listing.items.single().id)
                assertEquals("Desktop Note", listing.items.single().title)
                assertEquals(setOf("desktop"), listing.items.single().tags)
            } finally {
                graph.httpClient.close()
                graph.appScope.cancel()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

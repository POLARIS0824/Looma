package com.example.looma.desktop

import com.example.looma.core.storage.AppPaths
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopDragAndDropTest {

    @Test
    fun filtersAndImportsDroppedMarkdownFilesIntoVault() = runTest {
        val vaultDir = Files.createTempDirectory("looma-dnd-vault").toFile()
        val dropDir = Files.createTempDirectory("looma-dnd-files").toFile()
        val appDataDir = Files.createTempDirectory("looma-dnd-appdata").toFile()
        try {
            val mdFile = dropDir.resolve("meeting.md").apply { writeText("# Meeting\n\nAgenda") }
            val markdownFile = dropDir.resolve("ideas.markdown").apply { writeText("Idea list") }
            val txtFile = dropDir.resolve("ignore.txt").apply { writeText("Ignored") }
            val subDir = dropDir.resolve("folder.md").apply { mkdirs() }

            val filtered = filterImportableMarkdownFiles(listOf(mdFile, markdownFile, txtFile, subDir))
            assertEquals(listOf(mdFile, markdownFile), filtered)

            val (graph, _) = createDesktopGraph(
                vaultDirectory = vaultDir,
                appPaths = AppPaths(baseDir = appDataDir),
            )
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
            appDataDir.deleteRecursively()
        }
    }

    @Test
    fun importMarkdownFilesDispatchesWorkOntoIoDispatcher() = runTest {
        val vaultDir = Files.createTempDirectory("looma-dnd-io-vault").toFile()
        val dropDir = Files.createTempDirectory("looma-dnd-io-files").toFile()
        val appDataDir = Files.createTempDirectory("looma-dnd-io-appdata").toFile()
        val dispatches = AtomicInteger(0)
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "looma-dnd-io-test")
        }
        val baseDispatcher = executor.asCoroutineDispatcher()
        val trackingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                dispatches.incrementAndGet()
                baseDispatcher.dispatch(context, block)
            }
        }
        try {
            val mdFile = dropDir.resolve("dropped.md").apply { writeText("# Dropped\n\nBody") }
            val (graph, _) = createDesktopGraph(
                vaultDirectory = vaultDir,
                appPaths = AppPaths(baseDir = appDataDir),
            )
            try {
                val imported = importMarkdownFiles(
                    files = listOf(mdFile),
                    noteStore = graph.notes,
                    ioDispatcher = trackingDispatcher,
                )
                assertEquals(1, imported.size)
                assertTrue(dispatches.get() >= 1)
            } finally {
                graph.httpClient.close()
                graph.appScope.cancel()
            }
        } finally {
            executor.shutdownNow()
            vaultDir.deleteRecursively()
            dropDir.deleteRecursively()
            appDataDir.deleteRecursively()
        }
    }
}

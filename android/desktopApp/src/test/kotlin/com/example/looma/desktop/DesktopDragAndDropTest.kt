package com.example.looma.desktop

import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.note.ui.editor.EditorMediaPasteItem
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun writeSamplePng(file: File) {
    val img = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    try {
        g.color = Color.BLUE
        g.fillRect(0, 0, 4, 4)
    } finally {
        g.dispose()
    }
    ImageIO.write(img, "png", file)
}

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

    @Test
    fun classifiesMarkdownImageAndUnsupportedDroppedFiles() {
        val dropDir = Files.createTempDirectory("looma-dnd-classify").toFile()
        try {
            val md = dropDir.resolve("a.md").apply { writeText("md") }
            val markdown = dropDir.resolve("b.markdown").apply { writeText("md") }
            val png = dropDir.resolve("c.png").apply { writeSamplePng(this) }
            val jpg = dropDir.resolve("d.JPG").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val jpeg = dropDir.resolve("e.jpeg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val webp = dropDir.resolve("f.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val gif = dropDir.resolve("g.gif").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val bmp = dropDir.resolve("h.bmp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val txt = dropDir.resolve("i.txt").apply { writeText("ignored") }
            val folder = dropDir.resolve("dir.png").apply { mkdirs() }

            val classified = classifyDroppedFiles(
                listOf(md, markdown, png, jpg, jpeg, webp, gif, bmp, txt, folder),
            )
            assertEquals(listOf(md, markdown), classified.markdownFiles)
            assertEquals(listOf(png, jpg, jpeg, webp, gif, bmp), classified.imageFiles)
            assertEquals(listOf(txt, folder), classified.unsupportedFiles)
            assertEquals(DesktopDropKind.Mixed, classified.dropKind)
            assertTrue(classified.hasSupportedFiles)
        } finally {
            dropDir.deleteRecursively()
        }
    }

    @Test
    fun importMarkdownFilesSkipsDuplicatesForExistingAndInVaultFiles() = runTest {
        val vaultDir = Files.createTempDirectory("looma-dnd-dedup-vault").toFile()
        val dropDir = Files.createTempDirectory("looma-dnd-dedup-files").toFile()
        val appDataDir = Files.createTempDirectory("looma-dnd-dedup-appdata").toFile()
        try {
            val externalFile = dropDir.resolve("meeting.md").apply { writeText("# Meeting\n\nNotes") }
            val subDir = vaultDir.resolve("work").apply { mkdirs() }
            val inVaultFile = subDir.resolve("existing.md").apply { writeText("# Existing") }

            val (graph, _) = createDesktopGraph(
                vaultDirectory = vaultDir,
                appPaths = AppPaths(baseDir = appDataDir),
            )
            try {
                val firstImport = importMarkdownFilesDetailed(listOf(externalFile), graph.notes)
                assertEquals(1, firstImport.imported.size)
                assertTrue(firstImport.skippedExisting.isEmpty())

                val secondImport = importMarkdownFilesDetailed(listOf(externalFile), graph.notes)
                assertTrue(secondImport.imported.isEmpty())
                assertEquals(1, secondImport.skippedExisting.size)

                val inVaultImport = importMarkdownFilesDetailed(listOf(inVaultFile), graph.notes)
                assertTrue(inVaultImport.imported.isEmpty())
                assertEquals(1, inVaultImport.skippedExisting.size)

                val listing = graph.noteIndex.refresh(force = true)
                assertEquals(2, listing.items.size)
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
    fun readDroppedImageFilesEnforcesMaxImageBytesAndReportsErrors() = runTest {
        val dropDir = Files.createTempDirectory("looma-dnd-images").toFile()
        try {
            val validPng = dropDir.resolve("ok.png").apply { writeSamplePng(this) }
            val oversizedPng = dropDir.resolve("too-big.png").apply { writeBytes(ByteArray(2048) { 7 }) }
            val unsupportedTxt = dropDir.resolve("doc.txt").apply { writeText("nope") }

            val items = readDroppedImageFiles(
                files = listOf(validPng, oversizedPng, unsupportedTxt),
                maxImageBytes = 1024,
            )
            assertEquals(3, items.size)
            val first = items[0] as EditorMediaPasteItem.Media
            assertEquals("ok.png", first.media.displayName)
            assertEquals("image/png", first.media.mimeType)
            assertEquals(ImageInsertFailure.ImageTooLarge, (items[1] as EditorMediaPasteItem.Failed).failure)
            assertEquals(ImageInsertFailure.Unsupported, (items[2] as EditorMediaPasteItem.Failed).failure)
        } finally {
            dropDir.deleteRecursively()
        }
    }

    @Test
    fun unifiedDropControllerManagesOverlayAndRejectsUnsupportedDrops() {
        val dropDir = Files.createTempDirectory("looma-dnd-listener").toFile()
        try {
            val png = dropDir.resolve("pic.png").apply { writeSamplePng(this) }
            val md = dropDir.resolve("note.md").apply { writeText("# Note") }
            val txt = dropDir.resolve("other.txt").apply { writeText("nope") }

            val overlayHistory = mutableListOf<DesktopDragOverlayState>()
            val droppedBatches = mutableListOf<ClassifiedDroppedFiles>()
            val unsupportedBatches = mutableListOf<List<File>>()
            val controller = UnifiedDropController(
                onDragStateChanged = { overlayHistory += it },
                onUnsupportedDrop = { unsupportedBatches += it },
                onFilesDropped = { droppedBatches += it },
            )

            var accepted = false
            var rejected = false
            controller.handleDrag(
                isFileListSupported = true,
                readFiles = { listOf(png) },
                acceptDrag = { accepted = true },
                rejectDrag = { rejected = true },
            )
            assertTrue(accepted)
            assertFalse(rejected)
            assertEquals(DesktopDragOverlayState.Active(DesktopDropKind.Image), overlayHistory.last())

            controller.handleDragExit()
            assertEquals(DesktopDragOverlayState.Hidden, overlayHistory.last())

            accepted = false
            rejected = false
            controller.handleDrag(
                isFileListSupported = true,
                readFiles = { listOf(txt) },
                acceptDrag = { accepted = true },
                rejectDrag = { rejected = true },
            )
            assertFalse(accepted)
            assertTrue(rejected)
            assertEquals(DesktopDragOverlayState.Hidden, overlayHistory.last())

            accepted = false
            rejected = false
            controller.handleDrag(
                isFileListSupported = false,
                readFiles = { emptyList() },
                acceptDrag = { accepted = true },
                rejectDrag = { rejected = true },
            )
            assertFalse(accepted)
            assertTrue(rejected)
            assertEquals(DesktopDragOverlayState.Hidden, overlayHistory.last())

            accepted = false
            rejected = false
            controller.handleDrag(
                isFileListSupported = true,
                readFiles = { error("unavailable until drop") },
                acceptDrag = { accepted = true },
                rejectDrag = { rejected = true },
            )
            assertTrue(accepted)
            assertEquals(DesktopDragOverlayState.Active(DesktopDropKind.Generic), overlayHistory.last())

            var dropAccepted = false
            var dropRejected = false
            var dropCompleted: Boolean? = null
            controller.handleDrop(
                isFileListSupported = true,
                readFiles = { listOf(md, png) },
                acceptDrop = { dropAccepted = true },
                rejectDrop = { dropRejected = true },
                dropComplete = { dropCompleted = it },
            )
            assertTrue(dropAccepted)
            assertFalse(dropRejected)
            assertEquals(true, dropCompleted)
            assertEquals(DesktopDragOverlayState.Hidden, overlayHistory.last())
            assertEquals(1, droppedBatches.size)
            assertEquals(listOf(md), droppedBatches.single().markdownFiles)
            assertEquals(listOf(png), droppedBatches.single().imageFiles)

            dropAccepted = false
            dropRejected = false
            dropCompleted = null
            controller.handleDrop(
                isFileListSupported = true,
                readFiles = { listOf(txt) },
                acceptDrop = { dropAccepted = true },
                rejectDrop = { dropRejected = true },
                dropComplete = { dropCompleted = it },
            )
            assertTrue(dropAccepted)
            assertEquals(false, dropCompleted)
            assertEquals(DesktopDragOverlayState.Hidden, overlayHistory.last())
            assertEquals(listOf(listOf(txt)), unsupportedBatches)
            assertEquals(1, droppedBatches.size)
        } finally {
            dropDir.deleteRecursively()
        }
    }
}

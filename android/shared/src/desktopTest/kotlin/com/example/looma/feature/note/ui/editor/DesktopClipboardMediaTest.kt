@file:OptIn(ExperimentalComposeUiApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.note.ConflictCopy
import com.example.looma.core.note.LineEnding
import com.example.looma.core.note.Note
import com.example.looma.core.note.NoteDocument
import com.example.looma.core.note.NoteWriteMode
import com.example.looma.core.note.RelocationOutcome
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.note.NoteStoragePort
import com.example.looma.feature.note.NoteWikiPort
import com.example.looma.feature.note.data.NoteEditorPrefs
import com.example.looma.feature.note.ui.NoteLoad
import com.example.looma.feature.note.ui.NoteNotice
import com.example.looma.feature.note.ui.NoteSession
import java.awt.Color
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private class TestClipboard(initial: Transferable? = null) : Clipboard {
    private var entry: ClipEntry? = initial?.let(::ClipEntry)

    override suspend fun getClipEntry(): ClipEntry? = entry

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        entry = clipEntry
    }

    fun setTransferable(transferable: Transferable?) {
        entry = transferable?.let(::ClipEntry)
    }
}

private class MultiFlavorTransferable(
    private val payloads: Map<DataFlavor, Any>,
) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = payloads.keys.toTypedArray()

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = payloads.containsKey(flavor)

    override fun getTransferData(flavor: DataFlavor): Any =
        payloads[flavor] ?: throw UnsupportedFlavorException(flavor)
}

private fun sampleBufferedImage(width: Int = 8, height: Int = 8): BufferedImage {
    val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    try {
        g.color = Color(0x3E, 0x63, 0x73)
        g.fillRect(0, 0, width, height)
    } finally {
        g.dispose()
    }
    return img
}

private class ClipboardTestNoteStoragePort(
    private val noteId: NoteId,
    private val initialContent: String = "",
) : NoteStoragePort {
    override suspend fun document(id: NoteId, requireUtf8: Boolean): NoteDocument =
        NoteDocument(
            id = noteId,
            content = initialContent,
            revision = NoteRevision.of(initialContent.toByteArray()),
            modifiedAt = Instant.EPOCH,
            lineEnding = LineEnding.LF,
        )

    override suspend fun save(
        id: NoteId,
        content: String,
        mode: NoteWriteMode,
        lineEnding: LineEnding,
    ): Note = Note(
        id = id,
        title = "Test",
        content = content,
        modifiedAt = Instant.EPOCH,
        tags = emptySet(),
        revision = NoteRevision.of(content.toByteArray()),
        lineEnding = lineEnding,
    )

    override suspend fun saveConflictCopy(
        id: NoteId,
        content: String,
        previous: ConflictCopy?,
        lineEnding: LineEnding,
    ): ConflictCopy = error("Unused")

    override suspend fun discardConflictCopy(id: NoteId, copy: ConflictCopy) = Unit

    override suspend fun discardNote(id: NoteId, expectedRevision: NoteRevision) = Unit

    override suspend fun renameNote(id: NoteId, newName: String): RelocationOutcome = error("Unused")

    override suspend fun imageContext(id: NoteId) = error("Unused")
}

private object ClipboardTestNoteWikiPort : NoteWikiPort {
    override val changes = emptyFlow<com.example.looma.core.index.IndexChange>()

    override suspend fun wikiContext(id: NoteId): WikiContext = WikiContext.Empty
}

class DesktopClipboardMediaTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun extractsPngFromImageFlavorOnBackgroundDispatcher() = runTest {
        val dispatches = AtomicInteger(0)
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "clipboard-media-io-test")
        }
        val baseDispatcher = executor.asCoroutineDispatcher()
        val trackingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                dispatches.incrementAndGet()
                baseDispatcher.dispatch(context, block)
            }
        }
        try {
            val transferable = MultiFlavorTransferable(
                mapOf(DataFlavor.imageFlavor to sampleBufferedImage()),
            )
            val payload = extractClipboardPayload(
                transferable = transferable,
                allowMedia = true,
                ioDispatcher = trackingDispatcher,
            )
            assertTrue(payload is DesktopClipboardPayload.MediaBatch)
            val items = (payload as DesktopClipboardPayload.MediaBatch).items
            assertEquals(1, items.size)
            val mediaItem = items.single() as EditorMediaPasteItem.Media
            assertEquals("clipboard.png", mediaItem.media.displayName)
            assertEquals("image/png", mediaItem.media.mimeType)
            assertTrue(mediaItem.media.bytes.size >= 8)
            assertEquals(0x89.toByte(), mediaItem.media.bytes[0])
            assertEquals(0x50.toByte(), mediaItem.media.bytes[1])
            assertEquals(0x4E.toByte(), mediaItem.media.bytes[2])
            assertEquals(0x47.toByte(), mediaItem.media.bytes[3])
            assertTrue(dispatches.get() >= 1)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun reportsImageTooLargeWhenEncodedBitmapExceedsMaxBytes() = runTest {
        val transferable = MultiFlavorTransferable(
            mapOf(DataFlavor.imageFlavor to sampleBufferedImage(32, 32)),
        )
        val payload = extractClipboardPayload(
            transferable = transferable,
            allowMedia = true,
            maxImageBytes = 16,
        )
        assertTrue(payload is DesktopClipboardPayload.MediaBatch)
        val failed = (payload as DesktopClipboardPayload.MediaBatch).items.single() as EditorMediaPasteItem.Failed
        assertEquals(ImageInsertFailure.ImageTooLarge, failed.failure)
    }

    @Test
    fun extractsValidAndFailedItemsFromJavaFileListFlavor() = runTest {
        val tempDir = Files.createTempDirectory("looma-clipboard-files").toFile()
        try {
            val validPng = File(tempDir, "shot.png").also {
                ImageIO.write(sampleBufferedImage(4, 4), "png", it)
            }
            val oversizedPng = File(tempDir, "huge.png").also {
                it.writeBytes(ByteArray(2048) { 1 })
            }
            val unsupportedTxt = File(tempDir, "notes.txt").also {
                it.writeText("plain text")
            }

            val transferable = MultiFlavorTransferable(
                mapOf(DataFlavor.javaFileListFlavor to listOf(validPng, oversizedPng, unsupportedTxt)),
            )
            val payload = extractClipboardPayload(
                transferable = transferable,
                allowMedia = true,
                maxImageBytes = 1024,
            )
            assertTrue(payload is DesktopClipboardPayload.MediaBatch)
            val items = (payload as DesktopClipboardPayload.MediaBatch).items
            assertEquals(3, items.size)
            val first = items[0] as EditorMediaPasteItem.Media
            assertEquals("shot.png", first.media.displayName)
            assertEquals("image/png", first.media.mimeType)
            assertEquals(ImageInsertFailure.ImageTooLarge, (items[1] as EditorMediaPasteItem.Failed).failure)
            assertEquals(ImageInsertFailure.Unsupported, (items[2] as EditorMediaPasteItem.Failed).failure)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun fallsBackToPlainTextWhenNoImagePayloadPresent() = runTest {
        val tempDir = Files.createTempDirectory("looma-clipboard-fallback").toFile()
        try {
            val txtFile = File(tempDir, "readme.txt").apply { writeText("hi") }
            val mixedNonImage = MultiFlavorTransferable(
                mapOf(
                    DataFlavor.javaFileListFlavor to listOf(txtFile),
                    DataFlavor.stringFlavor to "fallback text",
                ),
            )
            val mixedResult = extractClipboardPayload(mixedNonImage, allowMedia = true)
            assertEquals(DesktopClipboardPayload.PlainText("fallback text"), mixedResult)

            val imageWithTextWhenMediaDisabled = MultiFlavorTransferable(
                mapOf(
                    DataFlavor.imageFlavor to sampleBufferedImage(),
                    DataFlavor.stringFlavor to "plain only",
                ),
            )
            val disabledResult = extractClipboardPayload(imageWithTextWhenMediaDisabled, allowMedia = false)
            assertEquals(DesktopClipboardPayload.PlainText("plain only"), disabledResult)

            val plainOnly = extractClipboardPayload(StringSelection("hello\r\nworld"), allowMedia = true)
            assertEquals(DesktopClipboardPayload.PlainText("hello\r\nworld"), plainOnly)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ctrlVPastesClipboardBitmapIntoOnPasteMediaCallback() {
        val buffer = NoteBuffer(initialText = "Start ")
        val controller = NoteEditorController(buffer)
        val clipboard = TestClipboard(
            MultiFlavorTransferable(mapOf(DataFlavor.imageFlavor to sampleBufferedImage())),
        )
        val pastedBatches = mutableListOf<List<EditorMediaPasteItem>>()

        composeRule.setContent {
            LoomaTheme {
                CompositionLocalProvider(LocalClipboard provides clipboard) {
                    NoteBodyEditor(
                        controller = controller,
                        active = true,
                        onScrollChanged = {},
                        onPasteMedia = { pastedBatches += it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performClick()
        composeRule.waitForIdle()

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.V)
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) { pastedBatches.isNotEmpty() }

        assertEquals(1, pastedBatches.size)
        val media = pastedBatches.single().single() as EditorMediaPasteItem.Media
        assertEquals("image/png", media.media.mimeType)
        assertEquals("Start ", buffer.snapshot())
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ctrlVPastesPlainTextWithoutRegressionWhenNoImagePayload() {
        val buffer = NoteBuffer(initialText = "")
        val controller = NoteEditorController(buffer)
        val clipboard = TestClipboard(StringSelection("line1\r\nline2"))
        val pastedBatches = mutableListOf<List<EditorMediaPasteItem>>()

        composeRule.setContent {
            LoomaTheme {
                CompositionLocalProvider(LocalClipboard provides clipboard) {
                    NoteBodyEditor(
                        controller = controller,
                        active = true,
                        onScrollChanged = {},
                        onPasteMedia = { pastedBatches += it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performClick()
        composeRule.waitForIdle()

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.V)
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) { buffer.snapshot() == "line1\nline2" }

        assertTrue(pastedBatches.isEmpty())
        assertEquals("line1\nline2", buffer.snapshot())
    }

    @Test
    fun semanticsPasteTextRoutesImageClipboardThroughOnPasteMedia() {
        val buffer = NoteBuffer(initialText = "")
        val controller = NoteEditorController(buffer)
        val clipboard = TestClipboard(
            MultiFlavorTransferable(mapOf(DataFlavor.imageFlavor to sampleBufferedImage())),
        )
        val pastedBatches = mutableListOf<List<EditorMediaPasteItem>>()

        composeRule.setContent {
            LoomaTheme {
                CompositionLocalProvider(LocalClipboard provides clipboard) {
                    NoteBodyEditor(
                        controller = controller,
                        active = true,
                        onScrollChanged = {},
                        onPasteMedia = { pastedBatches += it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performSemanticsAction(SemanticsActions.PasteText)
        composeRule.waitUntil(timeoutMillis = 5_000L) { pastedBatches.isNotEmpty() }

        assertEquals(1, pastedBatches.size)
        assertTrue(pastedBatches.single().single() is EditorMediaPasteItem.Media)
    }

    @Test
    fun noteSessionInsertImagesWithSerializesBatchPreservesUndoIsolationAndReportsFailures() =
        runTest {
            val noteId = NoteId(VaultId("vault-1"), NotePath("note.md"))
            val sessionScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
            try {
                val session = NoteSession(
                    scope = sessionScope,
                    notes = ClipboardTestNoteStoragePort(noteId, initialContent = "Intro"),
                    index = ClipboardTestNoteWikiPort,
                    prefs = flowOf(NoteEditorPrefs()),
                    initialId = noteId,
                    isNewNote = false,
                )
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { session.uiState.collect {} }
                advanceUntilIdle()
                assertEquals(NoteLoad.Ready, session.uiState.value.load)
                session.buffer.setSelection(androidx.compose.ui.text.TextRange(session.buffer.length))

                var onInsertedCalls = 0
                session.insertImagesWith(
                    inserts = listOf(
                        { ImageInsertResult.Inserted("![[first.png]]") },
                        { ImageInsertResult.Failed(ImageInsertFailure.ImageTooLarge) },
                        { ImageInsertResult.Inserted("![[second.png]]") },
                    ),
                    onInserted = { onInsertedCalls += 1 },
                )
                advanceUntilIdle()

                assertEquals(1, onInsertedCalls)
                assertEquals("Intro![[first.png]]\n![[second.png]]", session.buffer.snapshot())
                assertEquals(
                    listOf(NoteNotice.ImageFailed(ImageInsertFailure.ImageTooLarge)),
                    session.uiState.value.notices,
                )

                assertTrue(session.buffer.canUndo)
                session.buffer.undo()
                assertEquals("Intro![[first.png]]", session.buffer.snapshot())
                assertTrue(session.buffer.canUndo)
                session.buffer.undo()
                assertEquals("Intro", session.buffer.snapshot())
            } finally {
                sessionScope.cancel()
            }
        }
}

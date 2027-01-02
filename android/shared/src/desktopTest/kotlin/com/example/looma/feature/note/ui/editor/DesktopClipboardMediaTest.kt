@file:OptIn(
    ExperimentalComposeUiApi::class,
    InternalComposeUiApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class,
)

package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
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
import org.junit.Assert.assertFalse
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

    @Test
    fun mixedImageAndStringFlavorPrefersPlainTextWhileBlankOrNullFallsBackToImage() = runTest {
        val mixedOfficeClipboard = MultiFlavorTransferable(
            mapOf(
                DataFlavor.imageFlavor to sampleBufferedImage(),
                DataFlavor.stringFlavor to "Copied from Word",
            ),
        )
        assertEquals(
            DesktopClipboardPayload.PlainText("Copied from Word"),
            extractClipboardPayload(mixedOfficeClipboard, allowMedia = true),
        )

        val blankTextWithImage = MultiFlavorTransferable(
            mapOf(
                DataFlavor.imageFlavor to sampleBufferedImage(),
                DataFlavor.stringFlavor to "   \r\n\t ",
            ),
        )
        val blankFallback = extractClipboardPayload(blankTextWithImage, allowMedia = true)
        assertTrue(blankFallback is DesktopClipboardPayload.MediaBatch)
        val blankMedia = (blankFallback as DesktopClipboardPayload.MediaBatch).items.single() as EditorMediaPasteItem.Media
        assertEquals("image/png", blankMedia.media.mimeType)

        val nullTextWithImage = object : Transferable {
            private val image = sampleBufferedImage()
            override fun getTransferDataFlavors(): Array<DataFlavor> =
                arrayOf(DataFlavor.imageFlavor, DataFlavor.stringFlavor)

            override fun isDataFlavorSupported(flavor: DataFlavor): Boolean =
                flavor == DataFlavor.imageFlavor || flavor == DataFlavor.stringFlavor

            override fun getTransferData(flavor: DataFlavor): Any =
                when (flavor) {
                    DataFlavor.imageFlavor -> image
                    DataFlavor.stringFlavor -> throw UnsupportedFlavorException(flavor)
                    else -> throw UnsupportedFlavorException(flavor)
                }
        }
        val nullFallback = extractClipboardPayload(nullTextWithImage, allowMedia = true)
        assertTrue(nullFallback is DesktopClipboardPayload.MediaBatch)
        val nullMedia = (nullFallback as DesktopClipboardPayload.MediaBatch).items.single() as EditorMediaPasteItem.Media
        assertEquals("image/png", nullMedia.media.mimeType)
    }

    @Test
    fun javaFileListImageWithStringFlavorStillPastesAsMediaUnlessMediaDisabled() = runTest {
        val tempDir = Files.createTempDirectory("looma-clipboard-file-and-string").toFile()
        try {
            val imageFile = File(tempDir, "diagram.png").also {
                ImageIO.write(sampleBufferedImage(4, 4), "png", it)
            }
            val fileManagerCopy = MultiFlavorTransferable(
                mapOf(
                    DataFlavor.javaFileListFlavor to listOf(imageFile),
                    DataFlavor.stringFlavor to imageFile.absolutePath,
                ),
            )
            val mediaResult = extractClipboardPayload(fileManagerCopy, allowMedia = true)
            assertTrue(mediaResult is DesktopClipboardPayload.MediaBatch)
            val mediaItem = (mediaResult as DesktopClipboardPayload.MediaBatch).items.single() as EditorMediaPasteItem.Media
            assertEquals("diagram.png", mediaItem.media.displayName)
            assertEquals("image/png", mediaItem.media.mimeType)

            val plainTextResult = extractClipboardPayload(fileManagerCopy, allowMedia = false)
            assertEquals(DesktopClipboardPayload.PlainText(imageFile.absolutePath), plainTextResult)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun handleDesktopKeyEventMarksShiftPasteAsPlainTextOnly() {
        val buffer = NoteBuffer(initialText = "")
        val controller = NoteEditorController(buffer)
        val measurer = object : DesktopParagraphMeasurer {
            override val defaultLineHeightPx: Float = 20f
            override val defaultFirstBaselinePx: Int = 16
            override val estimatedCharWidthPx: Float = 8f
            override fun measure(paragraphText: String, maxWidthPx: Int): MeasuredParagraph =
                MeasuredParagraph(
                    lines = listOf(VisualLineSlice(0, paragraphText.length, 0f, 20f)),
                    heightPx = 20f,
                    firstBaselinePx = 16,
                    xForLocalOffset = { it * 8f },
                    localOffsetForPosition = { x, _ -> (x / 8f).toInt().coerceIn(0, paragraphText.length) },
                )
        }
        val layout = DesktopEditorLayout(measurer)
        val viewport = DesktopEditorViewport(controller = controller, layout = layout)
        viewport.bind {}
        viewport.updateViewportSize(600, 400)

        val recordedFlags = mutableListOf<Boolean>()
        val events = listOf(
            KeyEvent(key = Key.V, type = KeyEventType.KeyDown, isCtrlPressed = true),
            KeyEvent(key = Key.V, type = KeyEventType.KeyDown, isCtrlPressed = true, isShiftPressed = true),
            KeyEvent(key = Key.V, type = KeyEventType.KeyDown, isMetaPressed = true),
            KeyEvent(key = Key.V, type = KeyEventType.KeyDown, isMetaPressed = true, isShiftPressed = true),
        )
        for (event in events) {
            assertTrue(
                handleDesktopKeyEvent(
                    event = event,
                    buffer = buffer,
                    viewport = viewport,
                    layout = layout,
                    requestPasteText = { plainTextOnly, _ -> recordedFlags += plainTextOnly },
                    setClipboardText = {},
                ),
            )
        }
        assertEquals(listOf(false, true, false, true), recordedFlags)
    }

    @Test
    fun contextMenuIncludesPasteAsPlainTextAfterPasteAndInvokesCallback() {
        var pasteClicks = 0
        var plainTextPasteClicks = 0
        val activeItems = buildDesktopEditorContextMenuItems(
            active = true,
            hasSelection = false,
            hasContent = true,
            canUndo = false,
            canRedo = false,
            cutLabel = "Cut",
            copyLabel = "Copy",
            pasteLabel = "Paste",
            pasteAsPlainTextLabel = "Paste as plain text",
            selectAllLabel = "Select All",
            undoLabel = "Undo",
            redoLabel = "Redo",
            onCut = {},
            onCopy = {},
            onPaste = { pasteClicks += 1 },
            onPasteAsPlainText = { plainTextPasteClicks += 1 },
            onSelectAll = {},
            onUndo = {},
            onRedo = {},
        )
        val pasteIndex = activeItems.indexOfFirst { it.label == "Paste" }
        val plainTextIndex = activeItems.indexOfFirst { it.label == "Paste as plain text" }
        assertTrue(pasteIndex >= 0)
        assertEquals(pasteIndex + 1, plainTextIndex)
        assertTrue(activeItems[plainTextIndex].enabled)
        activeItems[plainTextIndex].onClick()
        assertEquals(0, pasteClicks)
        assertEquals(1, plainTextPasteClicks)

        val inactiveItems = buildDesktopEditorContextMenuItems(
            active = false,
            hasSelection = false,
            hasContent = true,
            canUndo = false,
            canRedo = false,
            cutLabel = "Cut",
            copyLabel = "Copy",
            pasteLabel = "Paste",
            pasteAsPlainTextLabel = "Paste as plain text",
            selectAllLabel = "Select All",
            undoLabel = "Undo",
            redoLabel = "Redo",
            onCut = {},
            onCopy = {},
            onPaste = {},
            onPasteAsPlainText = {},
            onSelectAll = {},
            onUndo = {},
            onRedo = {},
        )
        assertFalse(inactiveItems[plainTextIndex].enabled)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ctrlVOnMixedImageAndTextClipboardPastesPlainTextWithoutUploadingImage() {
        val buffer = NoteBuffer(initialText = "")
        val controller = NoteEditorController(buffer)
        val clipboard = TestClipboard(
            MultiFlavorTransferable(
                mapOf(
                    DataFlavor.imageFlavor to sampleBufferedImage(),
                    DataFlavor.stringFlavor to "Cell A1\r\nCell A2",
                ),
            ),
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
        composeRule.waitUntil(timeoutMillis = 5_000L) { buffer.snapshot() == "Cell A1\nCell A2" }

        assertTrue(pastedBatches.isEmpty())
        assertEquals("Cell A1\nCell A2", buffer.snapshot())
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ctrlShiftVAndCmdShiftVBypassMediaPasteForImageFileClipboard() {
        val tempDir = Files.createTempDirectory("looma-clipboard-shift-v").toFile()
        try {
            val imageFile = File(tempDir, "photo.png").also {
                ImageIO.write(sampleBufferedImage(4, 4), "png", it)
            }
            val buffer = NoteBuffer(initialText = "")
            val controller = NoteEditorController(buffer)
            val clipboard = TestClipboard(
                MultiFlavorTransferable(
                    mapOf(
                        DataFlavor.javaFileListFlavor to listOf(imageFile),
                        DataFlavor.stringFlavor to "photo.png",
                    ),
                ),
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
                    withKeyDown(Key.ShiftLeft) {
                        pressKey(Key.V)
                    }
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) { buffer.snapshot() == "photo.png" }
            assertTrue(pastedBatches.isEmpty())

            surface.performKeyInput {
                withKeyDown(Key.MetaLeft) {
                    withKeyDown(Key.ShiftLeft) {
                        pressKey(Key.V)
                    }
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) { buffer.snapshot() == "photo.pngphoto.png" }
            assertTrue(pastedBatches.isEmpty())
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

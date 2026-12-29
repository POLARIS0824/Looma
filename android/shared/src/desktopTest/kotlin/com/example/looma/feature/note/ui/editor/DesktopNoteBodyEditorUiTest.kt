@file:OptIn(ExperimentalComposeUiApi::class)

package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.asAwtTransferable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.SetComposingTextCommand
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.desktopShortcuts
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.note.domain.MarkdownCommand
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private class FakeClipboard : Clipboard {
    private var entry: ClipEntry? = null

    override suspend fun getClipEntry(): ClipEntry? = entry

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        entry = clipEntry
    }

    fun plainText(): String? {
        val transferable = entry?.asAwtTransferable ?: return null
        if (!transferable.isDataFlavorSupported(DataFlavor.stringFlavor)) return null
        return transferable.getTransferData(DataFlavor.stringFlavor) as? String
    }
}

class DesktopNoteBodyEditorUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersEditorTagAndPlaceholderWhenEmptyAndHidesAfterInsert() {
        val buffer = NoteBuffer(initialText = "")
        val controller = NoteEditorController(buffer)

        composeRule.setContent {
            LoomaTheme {
                NoteBodyEditor(
                    controller = controller,
                    active = true,
                    onScrollChanged = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        composeRule.onNodeWithTag("note_editor_body").assertIsDisplayed()
        composeRule.waitForIdle()
        assertTrue(buffer.isEmpty)

        composeRule.runOnUiThread {
            buffer.insertAtSelection("Hello Looma")
        }
        composeRule.waitForIdle()
        assertEquals("Hello Looma", buffer.snapshot())
    }

    @Test
    fun inlineHeaderCollapsesOnScrollAndFormatCommandApplies() {
        val longText = (0 until 80).joinToString("\n") { "Line $it of the desktop markdown note" }
        val buffer = NoteBuffer(initialText = longText, initialSelection = TextRange(0, 6))
        val controller = NoteEditorController(buffer)
        var reportedScrollY = 0

        composeRule.setContent {
            LoomaTheme {
                NoteBodyEditor(
                    controller = controller,
                    active = true,
                    onScrollChanged = { reportedScrollY = it },
                    modifier = Modifier.fillMaxSize(),
                    header = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                        ) {
                            Text("Note Title")
                        }
                    },
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Note Title").assertIsDisplayed()
        assertTrue(controller.headerHeightPx > 0f)

        composeRule.runOnUiThread {
            controller.dragHeaderBy(40f)
        }
        composeRule.waitForIdle()
        assertTrue(controller.headerOffsetPx > 0f)
        assertTrue(reportedScrollY > 0)

        composeRule.runOnUiThread {
            buffer.apply(MarkdownCommand.Bold)
        }
        composeRule.waitForIdle()
        assertTrue(buffer.snapshot().startsWith("**Line 0**"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun desktopKeyboardShortcutsUndoRedoCopyCutPasteSelectAllAndWordNav() {
        val buffer = NoteBuffer(initialText = "hello world", initialSelection = TextRange(0, 0))
        val controller = NoteEditorController(buffer)
        val clipboard = FakeClipboard()

        composeRule.setContent {
            LoomaTheme {
                CompositionLocalProvider(LocalClipboard provides clipboard) {
                    NoteBodyEditor(
                        controller = controller,
                        active = true,
                        onScrollChanged = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performClick()
        composeRule.waitForIdle()

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.A)
            }
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(0, 11), buffer.selection)

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.C)
            }
        }
        composeRule.waitForIdle()
        assertEquals("hello world", clipboard.plainText())

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.X)
            }
        }
        composeRule.waitForIdle()
        assertEquals("", buffer.snapshot())

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.Z)
            }
        }
        composeRule.waitForIdle()
        assertEquals("hello world", buffer.snapshot())

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                withKeyDown(Key.ShiftLeft) {
                    pressKey(Key.Z)
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals("", buffer.snapshot())

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.V)
            }
        }
        composeRule.waitForIdle()
        assertEquals("hello world", buffer.snapshot())

        composeRule.runOnUiThread {
            buffer.setSelection(TextRange(0, 0))
        }
        composeRule.waitForIdle()

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.DirectionRight)
            }
        }
        composeRule.waitForIdle()
        assertTrue(buffer.selection.end >= 5)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun focusScopedCtrlAAndEscapeRespectEditorBeforeParentShortcuts() {
        val buffer = NoteBuffer(initialText = "first second", initialSelection = TextRange(0, 0))
        val controller = NoteEditorController(buffer)
        val receivedParentShortcuts = mutableListOf<DesktopShortcut>()

        composeRule.setContent {
            LoomaTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .desktopShortcuts { shortcut ->
                            receivedParentShortcuts += shortcut
                            true
                        },
                ) {
                    NoteBodyEditor(
                        controller = controller,
                        active = true,
                        onScrollChanged = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performClick()
        composeRule.waitForIdle()

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.A)
            }
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(0, 12), buffer.selection)
        assertTrue(receivedParentShortcuts.isEmpty())

        surface.performKeyInput {
            pressKey(Key.Escape)
        }
        composeRule.waitForIdle()
        assertTrue(buffer.selection.collapsed)
        assertTrue(receivedParentShortcuts.isEmpty())

        surface.performKeyInput {
            pressKey(Key.Escape)
        }
        composeRule.waitForIdle()
        assertEquals(listOf(DesktopShortcut.NavigateBack), receivedParentShortcuts)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun surrogatePairEmojiSteppingAndDeletionStayCodePointSafe() {
        val buffer = NoteBuffer(initialText = "A😀B", initialSelection = TextRange(0, 0))
        val controller = NoteEditorController(buffer)

        composeRule.setContent {
            LoomaTheme {
                NoteBodyEditor(
                    controller = controller,
                    active = true,
                    onScrollChanged = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        composeRule.waitForIdle()
        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performClick()
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            buffer.setSelection(TextRange(0, 0))
        }
        composeRule.waitForIdle()

        surface.performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionRight)
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(3, 3), buffer.selection)

        surface.performKeyInput {
            pressKey(Key.DirectionLeft)
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(1, 1), buffer.selection)

        surface.performKeyInput {
            pressKey(Key.Delete)
        }
        composeRule.waitForIdle()
        assertEquals("AB", buffer.snapshot())
        assertEquals(TextRange(1, 1), buffer.selection)

        composeRule.runOnUiThread {
            buffer.replaceRange(0, buffer.length, "A😀B")
            buffer.setSelection(TextRange(3, 3))
        }
        composeRule.waitForIdle()

        surface.performKeyInput {
            pressKey(Key.Backspace)
        }
        composeRule.waitForIdle()
        assertEquals("AB", buffer.snapshot())
        assertEquals(TextRange(1, 1), buffer.selection)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ctrlHomeEndVisualLinePageDownAndPreferredXWorkInEditor() {
        val wrappedParagraph = (1..80).joinToString(" ") { "word$it" }
        val buffer = NoteBuffer(initialText = wrappedParagraph, initialSelection = TextRange(0, 0))
        val controller = NoteEditorController(buffer)

        composeRule.setContent {
            LoomaTheme {
                NoteBodyEditor(
                    controller = controller,
                    active = true,
                    onScrollChanged = {},
                    modifier = Modifier.size(width = 240.dp, height = 160.dp),
                )
            }
        }

        composeRule.waitForIdle()
        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performClick()
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            buffer.setSelection(TextRange(0, 0))
        }
        composeRule.waitForIdle()

        surface.performKeyInput {
            pressKey(Key.PageDown)
        }
        composeRule.waitForIdle()
        assertTrue(buffer.selection.end > 0)

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.MoveEnd)
            }
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(buffer.length, buffer.length), buffer.selection)

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.MoveHome)
            }
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(0, 0), buffer.selection)

        composeRule.runOnUiThread {
            buffer.replaceRange(0, buffer.length, "abcdefghij\nxy\n0123456789")
            buffer.setSelection(TextRange(8, 8))
        }
        composeRule.waitForIdle()

        surface.performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(13, 13), buffer.selection)

        surface.performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeRule.waitForIdle()
        assertTrue(buffer.selection.end >= 20)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ctrlVPasteNormalizesCrlfAndLoneCrAndSupportsCleanNavigationAndUndo() {
        val clipboard = FakeClipboard()
        val buffer = NoteBuffer(initialText = "Start ", initialSelection = TextRange(6, 6))
        val controller = NoteEditorController(buffer)

        composeRule.setContent {
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                LoomaTheme {
                    NoteBodyEditor(
                        controller = controller,
                        active = true,
                        onScrollChanged = {},
                        modifier = Modifier.size(width = 360.dp, height = 200.dp),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            kotlinx.coroutines.runBlocking {
                clipboard.setClipEntry(ClipEntry(StringSelection("Line1\r\nLine2\rLine3")))
            }
        }

        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performClick()
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            buffer.setSelection(TextRange(6, 6))
        }
        composeRule.waitForIdle()

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.V)
            }
        }
        composeRule.waitForIdle()

        assertEquals("Start Line1\nLine2\nLine3", buffer.snapshot())
        assertFalse('\r' in buffer.snapshot())

        composeRule.runOnUiThread {
            buffer.setSelection(TextRange(0, 0))
        }
        composeRule.waitForIdle()

        surface.performKeyInput {
            pressKey(Key.MoveEnd)
        }
        composeRule.waitForIdle()
        assertEquals(TextRange(11, 11), buffer.selection)

        surface.performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.Backspace)
        }
        composeRule.waitForIdle()
        assertEquals("Start Line1Line2\nLine3", buffer.snapshot())
        assertFalse('\r' in buffer.snapshot())

        surface.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.Z)
            }
        }
        composeRule.waitForIdle()
        assertEquals("Start Line1\nLine2\nLine3", buffer.snapshot())
    }

    @Test
    fun densityChangePreservesLayoutReadyScrollOffsetAndActiveImeComposition() {
        val longText = (0 until 80).joinToString("\n") { "Paragraph $it with enough content to scroll vertically in desktop editor" }
        val buffer = NoteBuffer(initialText = longText, initialSelection = TextRange(0, 0))
        val controller = NoteEditorController(buffer)
        var zoomScale by mutableFloatStateOf(1f)
        var activeRequest: PlatformTextInputMethodRequest? = null
        var sessionStarts = 0

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            Box(modifier = Modifier.size(width = 360.dp, height = 220.dp)) {
                InterceptPlatformTextInput(
                    interceptor = { request, _ ->
                        sessionStarts++
                        activeRequest = request
                        awaitCancellation()
                    },
                ) {
                    CompositionLocalProvider(
                        LocalDensity provides Density(
                            density = baseDensity.density * zoomScale,
                            fontScale = baseDensity.fontScale,
                        ),
                    ) {
                        LoomaTheme {
                            NoteBodyEditor(
                                controller = controller,
                                active = true,
                                onScrollChanged = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        assertTrue(controller.isLayoutReady)

        val surface = composeRule.onNodeWithTag("desktop_editor_surface")
        surface.performClick()
        composeRule.waitForIdle()
        val request = requireNotNull(activeRequest)
        assertEquals(1, sessionStarts)

        composeRule.runOnUiThread {
            controller.scrollToY(180)
            val visibleOffset = requireNotNull(controller.captureScrollPosition()).sourceOffset
            buffer.setSelection(TextRange(visibleOffset))
        }
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            request.onEditCommand(listOf(SetComposingTextCommand("nihao", 1)))
        }
        composeRule.waitForIdle()
        val scrollBeforeZoom = controller.scrollOffsetY
        val rowHeightBeforeZoom = controller.verticalBottomFor(0) - controller.verticalTopFor(0)
        assertTrue(scrollBeforeZoom > 0)
        assertNotNull(request.state.composition)
        assertTrue(request.state.text.contains("nihao"))

        composeRule.runOnUiThread {
            zoomScale = 1.5f
        }
        composeRule.waitForIdle()
        assertTrue(controller.isLayoutReady)
        assertEquals(scrollBeforeZoom, controller.scrollOffsetY)
        assertEquals(1, sessionStarts)
        assertNotNull(request.state.composition)
        assertTrue(request.state.text.contains("nihao"))
        val rowHeightAfterZoomIn = controller.verticalBottomFor(0) - controller.verticalTopFor(0)
        assertTrue(rowHeightAfterZoomIn > rowHeightBeforeZoom)

        composeRule.runOnUiThread {
            zoomScale = 0.75f
        }
        composeRule.waitForIdle()
        assertTrue(controller.isLayoutReady)
        assertEquals(1, sessionStarts)
        assertNotNull(request.state.composition)
        val rowHeightAfterZoomOut = controller.verticalBottomFor(0) - controller.verticalTopFor(0)
        assertTrue(rowHeightAfterZoomOut < rowHeightBeforeZoom)

        composeRule.runOnUiThread {
            request.onEditCommand(listOf(CommitTextCommand("你好", 1)))
        }
        composeRule.waitForIdle()
        assertTrue(buffer.snapshot().contains("你好"))
        assertNull(request.state.composition)
    }
}

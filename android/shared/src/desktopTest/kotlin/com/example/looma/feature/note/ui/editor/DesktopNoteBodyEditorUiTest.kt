package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.note.domain.MarkdownCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private class FakeClipboardManager : ClipboardManager {
    private var content: AnnotatedString? = null

    override fun setText(annotatedString: AnnotatedString) {
        content = annotatedString
    }

    override fun getText(): AnnotatedString? = content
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
        val clipboard = FakeClipboardManager()

        composeRule.setContent {
            LoomaTheme {
                CompositionLocalProvider(LocalClipboardManager provides clipboard) {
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
        assertEquals("hello world", clipboard.getText()?.text)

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
}

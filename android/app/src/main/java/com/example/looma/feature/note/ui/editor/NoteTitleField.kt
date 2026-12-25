package com.example.looma.feature.note.ui.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_title_hint
import com.example.looma.core.ui.input.MonotonicClock
import com.example.looma.feature.note.domain.titleEditFor
import com.example.looma.feature.note.ui.NoteTitleError
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun NoteTitleField(
    buffer: TextFieldState,
    fileName: String,
    isNewNote: Boolean,
    textStyle: TextStyle,
    focusRequester: FocusRequester,
    onCommit: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isRenaming: Boolean = false,
    requestInitialFocus: Boolean = false,
    onInitialFocusShown: () -> Unit = {},
    error: NoteTitleError? = null,
    onDone: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    var lastCommitted by remember { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current

    val latestFileName by rememberUpdatedState(fileName)
    val latestOnInitialFocusShown by rememberUpdatedState(onInitialFocusShown)
    val latestKeyboard by rememberUpdatedState(keyboard)

    if (!isRenaming) {
        LaunchedEffect(buffer, fileName) {
            if (!focused && buffer.text.toString() != fileName) {
                buffer.setTextAndPlaceCursorAtEnd(fileName)
            }
        }
    }

    if (error != null) {
        LaunchedEffect(buffer, error) {
            buffer.setTextAndPlaceCursorAtEnd(latestFileName)
        }
    }

    if (isNewNote && requestInitialFocus) {
        LaunchedEffect(buffer, focusRequester) {
            latestOnInitialFocusShown()
            focusRequester.requestFocus()
            buffer.edit { selection = TextRange(0, length) }
            latestKeyboard?.show()
        }
    }

    val commitDraft = {
        val edit = titleEditFor(buffer.text.toString(), fileName)
        if (edit.restoreFileName) {
            buffer.setTextAndPlaceCursorAtEnd(fileName)
            lastCommitted = null
        }
        edit.renameTo?.takeIf { it != lastCommitted }?.let { name ->
            lastCommitted = name
            onCommit(name)
        }
    }

    val latestFocusChange by rememberUpdatedState(onFocusChange)
    val latestCommit by rememberUpdatedState(commitDraft)
    DisposableEffect(Unit) {
        onDispose {
            if (focused) {
                focused = false
                latestFocusChange(false)
                latestCommit()
            }
        }
    }

    NoteTextField(
        state = buffer,
        active = true,
        textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged { focusState ->
                val wasFocused = focused
                focused = focusState.isFocused
                onFocusChange(focused)
                if (wasFocused && !focusState.isFocused) {
                    commitDraft()
                } else if (!wasFocused && focusState.isFocused) {
                    lastCommitted = null
                }
            },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        onKeyboardAction = {
            commitDraft()
            onDone()
        },
        decorator = TextFieldDecorator { innerTextField ->
            Box {
                if (buffer.text.isEmpty()) {
                    Text(
                        text = stringResource(Res.string.editor_title_hint),
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                innerTextField()
            }
        },
    )
}

@Composable
private fun NoteTextField(
    state: TextFieldState,
    active: Boolean,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    scrollState: ScrollState = rememberScrollState(),
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    decorator: TextFieldDecorator,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    var lastTouch by remember { mutableLongStateOf(0L) }
    var showInsertionHandle by remember { mutableStateOf(false) }
    val accessibility = LocalAccessibilityManager.current
    val timeout = accessibility?.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = 3_000L,
        containsIcons = true,
        containsText = false,
        containsControls = true,
    ) ?: 3_000L
    if (focused && active) {
        LaunchedEffect(state, timeout) {
            try {
                snapshotFlow { TitleScrollKey(lastTouch, state.selection, state.text) }.collectLatest {
                    showInsertionHandle = true
                    delay(timeout)
                    showInsertionHandle = false
                }
            } finally {
                showInsertionHandle = false
            }
        }
    }
    val selectionColors = LocalTextSelectionColors.current
    val hasSelection by remember(state) { derivedStateOf { !state.selection.collapsed } }
    val handleVisible = active && (hasSelection || showInsertionHandle)
    CompositionLocalProvider(
        LocalTextSelectionColors provides TextSelectionColors(
            handleColor = if (handleVisible) selectionColors.handleColor else Color.Transparent,
            backgroundColor = selectionColors.backgroundColor,
        ),
    ) {
        BasicTextField(
            state = state,
            modifier = modifier.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        lastTouch = MonotonicClock.uptimeMillis()
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                }
            },
            interactionSource = interactionSource,
            textStyle = textStyle,
            cursorBrush = SolidColor(if (active) MaterialTheme.colorScheme.primary else Color.Unspecified),
            lineLimits = lineLimits,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            onTextLayout = { layout -> layout()?.let { onTextLayout?.invoke(it) } },
            scrollState = scrollState,
            decorator = decorator,
        )
    }
}

private data class TitleScrollKey(
    val lastTouch: Long,
    val selection: TextRange,
    val text: CharSequence,
)

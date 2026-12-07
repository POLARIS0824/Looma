package com.example.looma.feature.note.ui.editor

import android.view.ViewGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFrom
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.looma.R
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.ui.theme.rememberNoteBodyTypeface
import com.example.looma.feature.note.ui.components.NoteEditorScrollbar
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import kotlin.math.roundToInt

@Composable
internal fun NoteBodyEditor(
    controller: NoteEditorController,
    active: Boolean,
    onScrollChanged: (offsetY: Int) -> Unit,
    modifier: Modifier = Modifier,
    hideUntilScrolled: Boolean = false,
    header: (@Composable () -> Unit)? = null,
) {
    val typeface = rememberNoteBodyTypeface()
    val bodyStyle = LoomaTokens.type.noteBody
    val density = LocalDensity.current
    val textSizePx = with(density) { bodyStyle.fontSize.toPx() }
    val cursorWidthPx = with(density) { CursorWidth.toPx() }
    val lineSpacingMultiplier = if (bodyStyle.fontSize.value > 0f) {
        bodyStyle.lineHeight.value / bodyStyle.fontSize.value
    } else {
        DefaultLineSpacingMultiplier
    }
    val colorScheme = MaterialTheme.colorScheme
    val noteCanvas = LoomaTokens.colors.noteCanvas
    val colors = remember(noteCanvas, colorScheme) {
        SoraColors(
            isDark = noteCanvas.luminance() < 0.5f,
            background = noteCanvas.toArgb(),
            text = colorScheme.onSurface.toArgb(),
            cursor = colorScheme.primary.toArgb(),
            selectionBg = colorScheme.primaryContainer.toArgb(),
            thumb = colorScheme.outlineVariant.toArgb(),
            thumbPressed = colorScheme.onSurfaceVariant.toArgb(),
            actionBg = colorScheme.surfaceContainerHigh.toArgb(),
            actionIcon = colorScheme.onSurface.toArgb(),
        )
    }
    val latestOnScroll by rememberUpdatedState(onScrollChanged)
    var firstRowBaselinePx by remember { mutableIntStateOf(0) }

    LaunchedEffect(header == null) {
        if (header == null) {
            controller.headerHeightPx = 0f
        }
    }

    Box(
        modifier = modifier
            .testTag("note_editor_body")
            .fillMaxWidth()
            .clipToBounds(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = PageMaxWidth)
                .fillMaxSize()
                .padding(horizontal = pageMargin()),
        ) {
            val headerHeightPx = controller.headerHeightPx
            val bodyTopPx = (headerHeightPx - controller.headerOffsetPx).coerceAtLeast(0f).roundToInt()
            val bodyTopDp = with(density) { bodyTopPx.toDp() }
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = bodyTopDp),
                factory = { ctx ->
                    LoomaCodeEditor(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        isWordwrap = true
                        isVerticalScrollBarEnabled = false
                        isLineNumberEnabled = false
                        isScalable = false
                        isHighlightCurrentLine = false
                        isHighlightCurrentBlock = false
                        isHighlightBracketPair = false
                        nonPrintablePaintingFlags = 0
                        props.symbolPairAutoCompletion = false
                        props.autoIndent = false
                        props.stickyScroll = false
                        props.highlightMatchingDelimiters = false
                        props.textBackgroundWrapTextOnly = true
                        getComponent(EditorAutoCompletion::class.java).isEnabled = false
                        alpha = 0f
                    }
                },
                update = { ed ->
                    ed.bodyTopPx = bodyTopPx
                    ed.headerHeightPx = headerHeightPx
                    ed.headerOffsetPx = controller.headerOffsetPx
                    ed.onHeaderOffsetChange = controller::updateHeaderOffset
                    val applied = ed.appliedStyle
                    if (applied?.typeface !== typeface) {
                        ed.typefaceText = typeface
                    }
                    if (applied?.textSizePx != textSizePx) {
                        ed.setTextSizePx(textSizePx)
                    }
                    if (applied?.lineSpacingMultiplier != lineSpacingMultiplier) {
                        ed.setLineSpacing(0f, lineSpacingMultiplier)
                    }
                    if (applied?.cursorWidthPx != cursorWidthPx) {
                        ed.setCursorWidth(cursorWidthPx)
                    }
                    if (applied?.colors != colors) {
                        ed.colorScheme = LoomaEditorColorScheme(colors.isDark, colors)
                    }
                    ed.appliedStyle = AppliedSoraStyle(typeface, textSizePx, lineSpacingMultiplier, cursorWidthPx, colors)
                    val baselinePx = ed.getRowBaseline(0)
                    if (firstRowBaselinePx != baselinePx) {
                        firstRowBaselinePx = baselinePx
                    }
                    if (ed.editable != active) {
                        ed.editable = active
                    }
                    val targetAlpha = if (controller.isLayoutReady && !hideUntilScrolled) 1f else 0f
                    if (ed.alpha != targetAlpha) {
                        ed.alpha = targetAlpha
                    }
                    controller.attach(ed) { y -> latestOnScroll(y) }
                },
                onRelease = { ed ->
                    controller.detach(ed)
                    ed.release()
                },
            )
            if (controller.buffer.isEmpty) {
                val baselineDp = if (firstRowBaselinePx > 0) {
                    with(density) { firstRowBaselinePx.toDp() }
                } else {
                    Dp.Unspecified
                }
                Text(
                    text = stringResource(R.string.editor_placeholder),
                    style = LoomaTokens.type.noteBody,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = bodyTopDp, start = CursorWidth)
                        .paddingFrom(FirstBaseline, before = baselineDp),
                )
            }
            if (header != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged {
                            controller.headerHeightPx = it.height.toFloat()
                        }
                        .graphicsLayer { translationY = -controller.headerOffsetPx }
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta -> controller.dragHeaderBy(-delta) },
                        ),
                ) {
                    header()
                }
            }
        }
        NoteEditorScrollbar(
            controller = controller,
            enabled = controller.isLayoutReady && !hideUntilScrolled,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight(),
        )
    }
}

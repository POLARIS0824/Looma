package com.example.looma.feature.note.ui.editor

import android.view.ViewGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.ui.theme.rememberNoteBodyTypeface
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion

@Composable
internal actual fun PlatformEditorSurface(
    controller: NoteEditorController,
    active: Boolean,
    hideUntilScrolled: Boolean,
    headerGeometry: EditorHeaderGeometry,
    onFirstRowBaselineChanged: (Int) -> Unit,
    onScrollChanged: (offsetY: Int) -> Unit,
    modifier: Modifier,
    onPasteMedia: ((List<EditorMediaPasteItem>) -> Unit)?,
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
    val holder = remember(controller) { AndroidEditorHolder() }
    headerGeometry.onGeometryChanged = {
        holder.editor?.let { ed ->
            ed.bodyTopPx = headerGeometry.bodyTopPx
            ed.headerHeightPx = headerGeometry.headerHeightPx
            ed.headerOffsetPx = headerGeometry.headerOffsetPx
        }
    }

    AndroidView(
        modifier = modifier,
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
                onHeaderOffsetChange = controller::updateHeaderOffset
            }.also { editor ->
                holder.editor = editor
                holder.viewport = SoraEditorViewport(editor, controller)
            }
        },
        update = { ed ->
            holder.editor = ed
            val viewport = holder.viewport?.takeIf { it.editor === ed }
                ?: SoraEditorViewport(ed, controller).also { holder.viewport = it }
            ed.onHeaderOffsetChange = controller::updateHeaderOffset
            val applied = ed.appliedStyle
            var styleChanged = applied == null
            if (applied?.typeface !== typeface) {
                ed.typefaceText = typeface
                styleChanged = true
            }
            if (applied?.textSizePx != textSizePx) {
                ed.setTextSizePx(textSizePx)
                styleChanged = true
            }
            if (applied?.lineSpacingMultiplier != lineSpacingMultiplier) {
                ed.setLineSpacing(0f, lineSpacingMultiplier)
                styleChanged = true
            }
            if (applied?.cursorWidthPx != cursorWidthPx) {
                ed.setCursorWidth(cursorWidthPx)
                styleChanged = true
            }
            if (applied?.colors != colors) {
                ed.colorScheme = LoomaEditorColorScheme(colors.isDark, colors)
                styleChanged = true
            }
            if (styleChanged) {
                ed.appliedStyle = AppliedSoraStyle(
                    typeface,
                    textSizePx,
                    lineSpacingMultiplier,
                    cursorWidthPx,
                    colors,
                )
            }
            onFirstRowBaselineChanged(ed.getRowBaseline(0))
            if (ed.editable != active) {
                ed.editable = active
            }
            val targetAlpha = if (controller.isLayoutReady && !hideUntilScrolled) 1f else 0f
            if (ed.alpha != targetAlpha) {
                ed.alpha = targetAlpha
            }
            viewport.bind(onScrollChanged)
        },
        onRelease = { ed ->
            if (holder.editor === ed) {
                holder.editor = null
            }
            holder.viewport?.takeIf { it.editor === ed }?.unbind()
            holder.viewport = null
            ed.release()
        },
    )
}

private class AndroidEditorHolder {
    var editor: LoomaCodeEditor? = null
    var viewport: SoraEditorViewport? = null
}

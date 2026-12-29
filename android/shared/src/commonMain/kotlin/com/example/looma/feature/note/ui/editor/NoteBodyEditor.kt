package com.example.looma.feature.note.ui.editor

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.PickedMedia
import com.example.looma.feature.note.ui.components.NoteEditorScrollbar
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.editor_placeholder
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

internal val CursorWidth = 2.dp
internal const val DefaultLineSpacingMultiplier = 1.5f

class EditorHeaderGeometry {
    var bodyTopPx: Int = 0
    var headerHeightPx: Float = 0f
    var headerOffsetPx: Float = 0f
    var lastReportedHeaderHeightPx: Float = Float.NaN
    var onGeometryChanged: (() -> Unit)? = null
}

sealed interface EditorMediaPasteItem {
    data class Media(val media: PickedMedia) : EditorMediaPasteItem
    data class Failed(val failure: ImageInsertFailure, val detail: String? = null) : EditorMediaPasteItem
}

@Composable
internal expect fun PlatformEditorSurface(
    controller: NoteEditorController,
    active: Boolean,
    hideUntilScrolled: Boolean,
    headerGeometry: EditorHeaderGeometry,
    onFirstRowBaselineChanged: (Int) -> Unit,
    onScrollChanged: (offsetY: Int) -> Unit,
    modifier: Modifier,
    onPasteMedia: ((List<EditorMediaPasteItem>) -> Unit)? = null,
)

@Composable
fun NoteBodyEditor(
    controller: NoteEditorController,
    active: Boolean,
    onScrollChanged: (offsetY: Int) -> Unit,
    modifier: Modifier = Modifier,
    hideUntilScrolled: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    onPasteMedia: ((List<EditorMediaPasteItem>) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val latestOnScroll by rememberUpdatedState(onScrollChanged)
    var firstRowBaselinePx by remember { mutableIntStateOf(0) }
    val headerGeometry = remember(controller) { EditorHeaderGeometry() }

    Box(
        modifier = modifier
            .testTag("note_editor_body")
            .fillMaxWidth()
            .clipToBounds(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Layout(
            modifier = Modifier
                .widthIn(max = PageMaxWidth)
                .fillMaxSize()
                .padding(horizontal = pageMargin()),
            content = {
                PlatformEditorSurface(
                    controller = controller,
                    active = active,
                    hideUntilScrolled = hideUntilScrolled,
                    headerGeometry = headerGeometry,
                    onFirstRowBaselineChanged = { baselinePx ->
                        if (firstRowBaselinePx != baselinePx) {
                            firstRowBaselinePx = baselinePx
                        }
                    },
                    onScrollChanged = { y -> latestOnScroll(y) },
                    modifier = Modifier.layoutId(EditorSlotId),
                    onPasteMedia = onPasteMedia,
                )
                if (controller.buffer.isEmpty) {
                    val baselineDp = if (firstRowBaselinePx > 0) {
                        with(density) { firstRowBaselinePx.toDp() }
                    } else {
                        Dp.Unspecified
                    }
                    Text(
                        text = stringResource(Res.string.editor_placeholder),
                        style = LoomaTokens.type.noteBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .layoutId(PlaceholderSlotId)
                            .padding(start = CursorWidth)
                            .paddingFrom(FirstBaseline, before = baselineDp),
                    )
                }
                if (header != null) {
                    Box(
                        modifier = Modifier
                            .layoutId(HeaderSlotId)
                            .fillMaxWidth()
                            .graphicsLayer { translationY = -controller.headerOffsetPx }
                            .draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState { delta -> controller.dragHeaderBy(-delta) },
                            ),
                    ) {
                        header()
                    }
                }
            },
        ) { measurables, constraints ->
            val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val headerPlaceable = measurables
                .firstOrNull { it.layoutId == HeaderSlotId }
                ?.measure(looseConstraints)
            val headerHeightPx = headerPlaceable?.height?.toFloat() ?: 0f
            if (headerGeometry.lastReportedHeaderHeightPx != headerHeightPx) {
                headerGeometry.lastReportedHeaderHeightPx = headerHeightPx
                controller.headerHeightPx = headerHeightPx
            }
            val headerOffsetPx = controller.headerOffsetPx
            val bodyTopPx = (headerHeightPx - headerOffsetPx).coerceAtLeast(0f).roundToInt()
            headerGeometry.bodyTopPx = bodyTopPx
            headerGeometry.headerHeightPx = headerHeightPx
            headerGeometry.headerOffsetPx = headerOffsetPx
            headerGeometry.onGeometryChanged?.invoke()
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val editorHeight = (height - bodyTopPx).coerceAtLeast(0)
            val editorPlaceable = measurables
                .first { it.layoutId == EditorSlotId }
                .measure(Constraints.fixed(width = width, height = editorHeight))
            val placeholderPlaceable = measurables
                .firstOrNull { it.layoutId == PlaceholderSlotId }
                ?.measure(
                    Constraints(
                        minWidth = 0,
                        maxWidth = width,
                        minHeight = 0,
                        maxHeight = editorHeight,
                    ),
                )
            layout(width, height) {
                editorPlaceable.placeRelative(0, bodyTopPx)
                placeholderPlaceable?.placeRelative(0, bodyTopPx)
                headerPlaceable?.placeRelative(0, 0)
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

private const val EditorSlotId = "editor"
private const val PlaceholderSlotId = "placeholder"
private const val HeaderSlotId = "header"

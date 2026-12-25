package com.example.looma.feature.note.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.looma.core.ui.components.LazyListScrollbar
import com.example.looma.core.ui.components.LoomaVerticalScrollbar
import com.example.looma.core.ui.components.ScrollbarSnapshot
import com.example.looma.core.ui.components.isDesktopScrollbarDefault
import com.example.looma.feature.note.ui.editor.NoteEditorController

private fun readEditorSnapshot(controller: NoteEditorController): ScrollbarSnapshot {
    val metrics = controller.scrollMetrics
    val canScroll = metrics.maxOffsetPx > 0f && metrics.viewportPx > 0f
    if (!canScroll) return ScrollbarSnapshot.Empty
    val contentHeight = metrics.viewportPx + metrics.maxOffsetPx
    val thumbSizeFraction = if (contentHeight > 0f) {
        (metrics.viewportPx / contentHeight).coerceIn(0f, 1f)
    } else {
        0f
    }
    val offsetFraction = (metrics.offsetPx / metrics.maxOffsetPx).coerceIn(0f, 1f)
    return ScrollbarSnapshot(
        thumbSizeFraction = thumbSizeFraction,
        offsetFraction = offsetFraction,
        canScroll = true,
    )
}

@Composable
fun NoteReadScrollbar(
    state: LazyListState,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    persistent: Boolean = isDesktopScrollbarDefault,
) {
    LazyListScrollbar(
        state = state,
        enabled = enabled,
        persistent = persistent,
        modifier = modifier,
    )
}

@Composable
fun NoteEditorScrollbar(
    controller: NoteEditorController,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    persistent: Boolean = isDesktopScrollbarDefault,
) {
    LoomaVerticalScrollbar(
        readSnapshot = { readEditorSnapshot(controller) },
        isScrolling = { false },
        scrollSignal = { controller.scrollMetrics.offsetPx.toBits().toLong() },
        enabled = enabled,
        persistent = persistent,
        onScrollToFraction = { controller.scrollToFraction(it) },
        modifier = modifier,
    )
}

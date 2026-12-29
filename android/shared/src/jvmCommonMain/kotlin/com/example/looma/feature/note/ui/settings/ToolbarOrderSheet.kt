@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.example.looma.feature.note.ui.settings

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.dialog_cancel
import com.example.looma.shared.resources.dialog_save
import com.example.looma.shared.resources.editor_bold
import com.example.looma.shared.resources.editor_bullet_list
import com.example.looma.shared.resources.editor_checklist
import com.example.looma.shared.resources.editor_code_block
import com.example.looma.shared.resources.editor_divider
import com.example.looma.shared.resources.editor_h1
import com.example.looma.shared.resources.editor_h2
import com.example.looma.shared.resources.editor_h3
import com.example.looma.shared.resources.editor_highlight
import com.example.looma.shared.resources.editor_inline_code
import com.example.looma.shared.resources.editor_insert_image
import com.example.looma.shared.resources.editor_italic
import com.example.looma.shared.resources.editor_link
import com.example.looma.shared.resources.editor_numbered_list
import com.example.looma.shared.resources.editor_quote
import com.example.looma.shared.resources.editor_redo
import com.example.looma.shared.resources.editor_strikethrough
import com.example.looma.shared.resources.editor_table
import com.example.looma.shared.resources.editor_undo
import com.example.looma.shared.resources.editor_wikilink
import com.example.looma.shared.resources.ic_drag_handle
import com.example.looma.shared.resources.ic_editor_bold
import com.example.looma.shared.resources.ic_editor_bullet_list
import com.example.looma.shared.resources.ic_editor_checklist
import com.example.looma.shared.resources.ic_editor_code
import com.example.looma.shared.resources.ic_editor_code_block
import com.example.looma.shared.resources.ic_editor_divider
import com.example.looma.shared.resources.ic_editor_file
import com.example.looma.shared.resources.ic_editor_h1
import com.example.looma.shared.resources.ic_editor_h2
import com.example.looma.shared.resources.ic_editor_h3
import com.example.looma.shared.resources.ic_editor_highlight
import com.example.looma.shared.resources.ic_editor_image
import com.example.looma.shared.resources.ic_editor_italic
import com.example.looma.shared.resources.ic_editor_link
import com.example.looma.shared.resources.ic_editor_numbered_list
import com.example.looma.shared.resources.ic_editor_quote
import com.example.looma.shared.resources.ic_editor_redo
import com.example.looma.shared.resources.ic_editor_strikethrough
import com.example.looma.shared.resources.ic_editor_table
import com.example.looma.shared.resources.ic_editor_undo
import com.example.looma.shared.resources.ic_editor_wikilink
import com.example.looma.shared.resources.settings_toolbar_order
import com.example.looma.shared.resources.toolbar_move_down
import com.example.looma.shared.resources.toolbar_move_up
import com.example.looma.shared.resources.toolbar_reset
import com.example.looma.core.ui.components.rememberExpandedSheetState
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.note.domain.ToolbarItem
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

@Composable
internal fun ToolbarOrderSheet(
    current: List<ToolbarItem>,
    onSave: (List<ToolbarItem>) -> Unit,
    onDismiss: () -> Unit,
) {
    var order by remember { mutableStateOf(current.filter { it.isAvailable }) }
    var draggedItem by remember { mutableStateOf<ToolbarItem?>(null) }
    var viewportY by remember { mutableFloatStateOf(0f) }
    var grabOffset by remember { mutableFloatStateOf(0f) }
    var viewportWidth by remember { mutableIntStateOf(0) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val handleZonePx = with(density) { 64.dp.toPx() }
    val edgeZonePx = with(density) { 48.dp.toPx() }
    val maxAutoScrollPx = with(density) { 14.dp.toPx() }
    val rowTops = remember { FloatArray(ToolbarItem.entries.size) }
    val rowHeights = remember { FloatArray(ToolbarItem.entries.size) }

    fun syncDragPosition() {
        val activeItem = draggedItem ?: return
        val currentIndex = order.indexOf(activeItem)
        if (currentIndex == -1) return
        val contentY = viewportY + scrollState.value
        val desiredTop = contentY - grabOffset
        val dragCenterY = desiredTop + rowHeights[currentIndex] / 2f
        var targetIndex = 0
        for (idx in order.indices) {
            if (idx != currentIndex && rowTops[idx] + rowHeights[idx] / 2f < dragCenterY) {
                targetIndex++
            }
        }
        if (targetIndex != currentIndex) {
            order = order.toMutableList().apply {
                add(targetIndex, removeAt(currentIndex))
            }
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    if (draggedItem != null) {
        LaunchedEffect(draggedItem) {
            while (draggedItem != null) {
                withFrameNanos { }
                val speed = toolbarEdgeScrollSpeed(
                    y = viewportY,
                    viewportHeight = viewportHeight.toFloat(),
                    edge = edgeZonePx,
                    maxSpeed = maxAutoScrollPx,
                )
                if (speed != 0f) {
                    val consumed = scrollState.dispatchRawDelta(speed)
                    if (consumed != 0f) {
                        syncDragPosition()
                    }
                }
            }
        }
    }

    val sheetState = rememberExpandedSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LoomaTokens.colors.sheet,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.settings_toolbar_order),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Box(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        viewportWidth = size.width
                        viewportHeight = size.height
                    }
                    .pointerInput(layoutDirection, handleZonePx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (order.isEmpty()) return@awaitEachGesture
                            val inHandleZone = if (layoutDirection == LayoutDirection.Rtl) {
                                down.position.x <= handleZonePx
                            } else {
                                down.position.x >= viewportWidth - handleZonePx
                            }
                            val slop = viewConfiguration.touchSlop
                            var currentPos = down.position
                            var readyToDrag = false

                            if (inHandleZone) {
                                var travel = Offset.Zero
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                                    if (!change.pressed || change.isConsumed) return@awaitEachGesture
                                    currentPos = change.position
                                    travel += change.position - change.previousPosition
                                    if (abs(travel.y) > slop || travel.getDistance() > slop) {
                                        change.consume()
                                        readyToDrag = true
                                        break
                                    }
                                }
                            } else {
                                var releasedOrMoved = false
                                val timedOut = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    var travel = Offset.Zero
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                        if (change == null || !change.pressed || change.isConsumed) {
                                            releasedOrMoved = true
                                            break
                                        }
                                        currentPos = change.position
                                        travel += change.position - change.previousPosition
                                        if (travel.getDistance() > slop) {
                                            releasedOrMoved = true
                                            break
                                        }
                                    }
                                } == null
                                if (timedOut && !releasedOrMoved) {
                                    readyToDrag = true
                                }
                            }

                            if (!readyToDrag) return@awaitEachGesture

                            val contentDownY = down.position.y + scrollState.value
                            val grabbedIndex = order.indices.minByOrNull { idx ->
                                val middle = rowTops[idx] + rowHeights[idx] / 2f
                                abs(middle - contentDownY)
                            } ?: 0
                            draggedItem = order[grabbedIndex]
                            viewportY = currentPos.y
                            grabOffset = (down.position.y + scrollState.value) - rowTops[grabbedIndex]
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            syncDragPosition()

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    change.consume()
                                    if (!change.pressed) break
                                    viewportY = change.position.y
                                    syncDragPosition()
                                }
                            } finally {
                                if (draggedItem != null) {
                                    draggedItem = null
                                    viewportY = 0f
                                    grabOffset = 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                }
                            }
                        }
                    },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    order.forEachIndexed { index, item ->
                        key(item) {
                            val label = stringResource(item.labelRes())
                            val upLabel = stringResource(Res.string.toolbar_move_up, label)
                            val downLabel = stringResource(Res.string.toolbar_move_down, label)
                            val isDragged = draggedItem == item
                            val listColors = if (isDragged) {
                                ListItemDefaults.segmentedColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    leadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    trailingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            } else {
                                ListItemDefaults.segmentedColors(
                                    containerColor = LoomaTokens.colors.card,
                                    trailingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index = index, count = order.size),
                                colors = listColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isDragged) 1f else 0f)
                                    .onPlaced { coordinates ->
                                        rowTops[index] = coordinates.positionInParent().y
                                        rowHeights[index] = coordinates.size.height.toFloat()
                                    }
                                    .graphicsLayer {
                                        translationY = if (draggedItem == item) {
                                            (viewportY + scrollState.value - grabOffset) - rowTops[index]
                                        } else {
                                            0f
                                        }
                                        shadowElevation = if (draggedItem == item) 6.dp.toPx() else 0f
                                    }
                                    .semantics {
                                        customActions = buildList {
                                            if (index > 0) {
                                                add(
                                                    CustomAccessibilityAction(upLabel) {
                                                        order = order.toMutableList().apply {
                                                            add(index - 1, removeAt(index))
                                                        }
                                                        true
                                                    },
                                                )
                                            }
                                            if (index < order.lastIndex) {
                                                add(
                                                    CustomAccessibilityAction(downLabel) {
                                                        order = order.toMutableList().apply {
                                                            add(index + 1, removeAt(index))
                                                        }
                                                        true
                                                    },
                                                )
                                            }
                                        }
                                    },
                                leadingContent = {
                                    Icon(
                                        painter = painterResource(item.iconRes()),
                                        contentDescription = null,
                                    )
                                },
                                trailingContent = {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_drag_handle),
                                        contentDescription = null,
                                    )
                                },
                            ) {
                                Text(label)
                            }
                        }
                    }
                }
            }
            TextButton(
                onClick = {
                    draggedItem = null
                    order = ToolbarItem.DEFAULT_ORDER.filter { it.isAvailable }
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.toolbar_reset))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(Res.string.dialog_cancel))
                }
                Button(
                    onClick = {
                        onSave(order + current.filterNot { it.isAvailable })
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(Res.string.dialog_save))
                }
            }
        }
    }
}

private fun toolbarEdgeScrollSpeed(
    y: Float,
    viewportHeight: Float,
    edge: Float,
    maxSpeed: Float,
): Float {
    if (viewportHeight <= 0f || edge <= 0f) return 0f
    return when {
        y < edge -> -maxSpeed * ((edge - y) / edge).coerceIn(0f, 1f)
        y > viewportHeight - edge -> maxSpeed * ((y - (viewportHeight - edge)) / edge).coerceIn(0f, 1f)
        else -> 0f
    }
}

private fun ToolbarItem.iconRes(): DrawableResource = when (this) {
    ToolbarItem.Undo -> Res.drawable.ic_editor_undo
    ToolbarItem.Redo -> Res.drawable.ic_editor_redo
    ToolbarItem.WikiLink -> Res.drawable.ic_editor_wikilink
    ToolbarItem.Bold -> Res.drawable.ic_editor_bold
    ToolbarItem.Italic -> Res.drawable.ic_editor_italic
    ToolbarItem.Strikethrough -> Res.drawable.ic_editor_strikethrough
    ToolbarItem.Highlight -> Res.drawable.ic_editor_highlight
    ToolbarItem.Link -> Res.drawable.ic_editor_link
    ToolbarItem.InlineCode -> Res.drawable.ic_editor_code
    ToolbarItem.Heading1 -> Res.drawable.ic_editor_h1
    ToolbarItem.Heading2 -> Res.drawable.ic_editor_h2
    ToolbarItem.Heading3 -> Res.drawable.ic_editor_h3
    ToolbarItem.BulletList -> Res.drawable.ic_editor_bullet_list
    ToolbarItem.NumberedList -> Res.drawable.ic_editor_numbered_list
    ToolbarItem.Checklist -> Res.drawable.ic_editor_checklist
    ToolbarItem.Quote -> Res.drawable.ic_editor_quote
    ToolbarItem.CodeBlock -> Res.drawable.ic_editor_code_block
    ToolbarItem.Table -> Res.drawable.ic_editor_table
    ToolbarItem.Divider -> Res.drawable.ic_editor_divider
    ToolbarItem.InsertImage -> Res.drawable.ic_editor_image
    ToolbarItem.InsertFile -> Res.drawable.ic_editor_file
}

private fun ToolbarItem.labelRes(): StringResource = when (this) {
    ToolbarItem.Undo -> Res.string.editor_undo
    ToolbarItem.Redo -> Res.string.editor_redo
    ToolbarItem.WikiLink -> Res.string.editor_wikilink
    ToolbarItem.Bold -> Res.string.editor_bold
    ToolbarItem.Italic -> Res.string.editor_italic
    ToolbarItem.Strikethrough -> Res.string.editor_strikethrough
    ToolbarItem.Highlight -> Res.string.editor_highlight
    ToolbarItem.Link -> Res.string.editor_link
    ToolbarItem.InlineCode -> Res.string.editor_inline_code
    ToolbarItem.Heading1 -> Res.string.editor_h1
    ToolbarItem.Heading2 -> Res.string.editor_h2
    ToolbarItem.Heading3 -> Res.string.editor_h3
    ToolbarItem.BulletList -> Res.string.editor_bullet_list
    ToolbarItem.NumberedList -> Res.string.editor_numbered_list
    ToolbarItem.Checklist -> Res.string.editor_checklist
    ToolbarItem.Quote -> Res.string.editor_quote
    ToolbarItem.CodeBlock -> Res.string.editor_code_block
    ToolbarItem.Table -> Res.string.editor_table
    ToolbarItem.Divider -> Res.string.editor_divider
    ToolbarItem.InsertImage -> Res.string.editor_insert_image
    ToolbarItem.InsertFile -> error("Unavailable toolbar item")
}

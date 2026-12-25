package com.example.looma.core.ui.components

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
actual fun PlatformContextMenuArea(
    items: () -> List<LoomaContextMenuItem>,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    ContextMenuArea(
        items = {
            items()
                .filter { it.enabled }
                .map { item -> ContextMenuItem(label = item.label, onClick = item.onClick) }
        },
    ) {
        if (modifier == Modifier) {
            content()
        } else {
            Box(modifier = modifier) {
                content()
            }
        }
    }
}

package com.example.looma.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier

@Immutable
data class LoomaContextMenuItem(
    val label: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

@Composable
expect fun PlatformContextMenuArea(
    items: () -> List<LoomaContextMenuItem>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
)
